# Tasks — BookEra

Status as of 2026-12-22: the release plan (`docs/plans/2026-12-22-release-plan.md`) is approved; T32 is done, and the code for **T33** and **T34** is written; both wait for their device checks. Its R1–R3, R5 and R6 are T32–T34, T35 and T36; R4 is the pending device checks of T29–T31.

Status as of 2026-12-21: AI Studio phase finished; local phase started with T21. T12, T26, T25, T15, T10, T11, T27, T21, T28, T29, T30 and T31 are done or awaiting evidence: the user accepted T11's missing-voice simulation, T27's 360dp screenshots (no issues) and skipping T15's optional PDF content-URI check on 2026-12-21; T28 makes the reader error card's "Back to library" button return to the library root; T29 fixes the T28 follow-up (a corrupt EPUB opened through a non-persistable content URI now shows the error card, and transient external opens stack over an open reader) with auto checks passing; T30 fixes T10's pre-submit "No matches found" and adds the optional "Match typed tashkeel" search mode with auto checks passing; T31 adds the Phase 1 Voices & engines directory (current engine, local/Arabic voices, network flags, system settings and voice-data launchers, and user-tapped third-party links) with auto checks passing; T29, T30 and T31 await device/human checks while the user's emulator is in use. Still open for user decision: T25 placeholder wording, voice Phase 2 / in-app voice packs (gated to v1.1), the installed-engine picker probe, and the listening test.

## Milestones

| Milestone | Tasks (in order) | Meaning |
|---|---|---|
| v0 (AI Studio) | T00–T12 | Built in AI Studio; T10–T12 wait for device checks in T21b |
| **v1.0** (done part) | T12 → T21a → T26 → T25 → T15 → T11 → T21b → T27 → T28 | Finished |
| v0.5 (internal) | T32 → T33 → T34 → T29–T31 device checks → T35 | Trustworthy base |
| v0.6 (internal) | T22a → T22b | Code split |
| v0.7 (internal) | T13a → T13b → T13c | Real PDF |
| v0.8 (internal) | T14a → T14b | Full EPUB |
| v0.9 (internal) | T17 | Background read-aloud |
| v1.0-rc (internal) | T23b → T23c → T23d → T20a → T20b → T24 | Release quality, then the user's phone |
| **v1.0** | T20c | First public APK, on GitHub |
| v1.0.x | T36 | Fixes and F-Droid |
| v1.1+ | T16, T18, T19, voice Phase 2 (voice packs / in-app downloads, D1 amendment), in-app update check (reconsider first), then sync / kashida / other stores | Multi-window, OpenReadEra formats, CBR, update check, gated voice packs |

EPUB approach decided 2026-12-22: own reader + Readium for complex and fixed-layout books. Tasks inside internal versions keep `milestone: v1.0`. Format: android-app-blueprint `references/task-format.md`.
T00–T12 come from the AI Studio plan; T13–T20 are the local (dsh) tasks.

## T00 — Skeleton, contracts, i18n, theme
- status: done
- milestone: v0 (AI Studio)
- depends: —
- fit: ai-studio=yes; dsh=yes
- size: M
- loop-safe: no
- done-in: ai-studio

### Goal
Project skeleton with the frozen contracts, Arabic + English, RTL, theme tokens and an empty Library screen.

### Requirements
- Everything in architecture.md; contracts exactly as in contracts.md.
- Theme tokens with three shell presets; empty Library screen with a navigation drawer.
- Settings: language switch (System / English / العربية) via per-app locales.

### Acceptance
- [auto] `gradlew assembleDebug` succeeds
- [device] App launches; switching to Arabic mirrors the drawer

## T01 — Data layer
- status: done
- milestone: v0 (AI Studio)
- depends: T00
- fit: ai-studio=yes; dsh=yes
- size: M
- loop-safe: yes
- done-in: ai-studio

### Requirements

Build the data layer under data/ using Room, DataStore and Paging 3.

Entities:
- BookEntity: id (auto), uri, treeUri (nullable), fileHash (indexed), displayName, title, author, series, seriesIndex, language, format (BookFormat), coverPath, fileSizeBytes, lastModifiedMs, folderPath, readingStatus (NONE, READING_NOW, TO_READ, HAVE_READ), isFavorite, isAvailable, isInTrash, addedAt, lastOpenedAt.
- ReadingProgressEntity: fileHash (primary key), locatorJson (Locator), totalProgression, updatedAt.
- AnnotationEntity: id, fileHash (indexed), kind (HIGHLIGHT, NOTE, BOOKMARK), locatorJson, endLocatorJson (nullable, end of a highlight), quotedText, noteText, colorKey (YELLOW, GREEN, BLUE, PINK, ORANGE), bookTitleSnapshot, createdAt, updatedAt.
- CollectionEntity: id, name, createdAt. BookCollectionCrossRef: collectionId, fileHash.
- WatchedFolderEntity: treeUri, displayName, lastScannedAt, bookCount.

Rules:
- Progress, annotations and collection links are keyed by fileHash with NO foreign keys and NO cascade delete. Deleting a BookEntity must never delete them.
- Store Locator as JSON with kotlinx.serialization.
- DAOs return PagingSource for: library list (filter by status, favorite, format, folder, collection, trash, search text; sort by last opened, title, author, size, progress, added), annotations list (filter by book, color, kind).
- DAOs also return Flows for: authors with counts, series with counts, formats with counts, folders with counts, duplicates (fileHash with more than one row).
- DataStore settings: shell theme, language, reader mode, font family, font size, line spacing, margins, alignment, hyphenation, page turn direction (auto/LTR/RTL), library view (list/grid), library sort.
- Write repository classes (LibraryRepository, AnnotationRepository, SettingsRepository) and wire them in AppContainer.
- Add unit tests for the DAOs, including a test that deleting a book keeps its progress and annotations.

### Acceptance
- [auto] App builds and launches (passed in AI Studio)
- [auto] DAO tests pass (passed in AI Studio)
- [human] Settings screen still switches language and the drawer mirrors in Arabic (passed in AI Studio)

## T02 — Debug tools: test library and diagnostics
- status: done
- milestone: v0 (AI Studio)
- depends: T01
- fit: ai-studio=yes; dsh=yes
- size: M
- loop-safe: no
- done-in: ai-studio

### Requirements

Add two debug-only tools, visible only in debug builds, under Settings > Developer.

1) "Seed test library": generate sample files IN CODE (no downloaded books) and write them to Download/BookEra-test/ through MediaStore.Downloads:
- english.txt (about 300 KB of generated English paragraphs with chapter headings)
- arabic.txt (about 100 KB of generated Arabic paragraphs, some with full tashkeel, UTF-8)
- arabic-windows1256.txt (short Arabic text encoded as Windows-1256, to test encoding detection)
- sample.fb2 (2 chapters, a footnote, an embedded cover image, Arabic and English sections)
- sample.docx (Heading 1/2 styles, bold/italic, a table, an image, a footnote)
- sample.epub (EPUB 3 with OPF metadata, nav, a cover, 3 chapters)
- sample.pdf (5 pages with text, created with android.graphics.pdf.PdfDocument)
- sample.cbz (12 numbered PNG pages named 1.png .. 12.png to test natural sort)
- duplicate-of-english.txt (byte-identical copy of english.txt)
Also add "Move a test file" which moves english.txt into Download/BookEra-test/moved/, to test move detection.

2) "Diagnostics" screen showing: storage access tier (All-files granted or not, SAF folders), number of books per format, last scan time and duration, per-book fileHash, available TextToSpeech engines and voices (with language tags), app version, and the last 200 log lines from an in-app ring-buffer logger. Add a "Copy report" button.

### Acceptance
- [device] Seeding creates all 9 files (check in the emulator's Files app) (passed in AI Studio)
- [device] Diagnostics opens and lists TTS engines (an empty list is acceptable in the emulator) (passed in AI Studio)

## T03 — Discovery and file identity
- status: done
- milestone: v0 (AI Studio)
- depends: T01, T02
- fit: ai-studio=yes; dsh=yes
- size: L
- split: T03a scanner + hashing + reconciliation tests; T03b permission tiers + setup UI
- loop-safe: no
- done-in: ai-studio

### Requirements

Implement book discovery in data/scan/.

Access tiers:
- Tier A: All-files access. Declare MANAGE_EXTERNAL_STORAGE (and READ_EXTERNAL_STORAGE with maxSdkVersion 32 for older devices). Show a clear explanation screen in English and Arabic before sending the user to the system settings page (ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION). With access, walk shared storage with java.io.File, skipping Android/data, Android/obb, hidden folders and folders the user excluded.
- Tier B: if the user declines, offer "Add folder" (OpenDocumentTree, persisted permission, scanned with DocumentsContract.buildChildDocumentsUriUsingTree + ContentResolver.query, never DocumentFile) and "Open files" (OpenMultipleDocuments, persisted). Explain that Android does not allow choosing the Download folder root, so the user should pick sub-folders.
- On first launch show a setup card offering both tiers. Users can change tier later in Settings.

Scanning:
- Recognize formats by extension and magic bytes: epub, pdf, txt, fb2, fb2.zip, docx, cbz, and also mobi, azw3, djvu, doc, rtf, odt, chm, cbr (indexed now, marked "coming soon" in the reader).
- Skip a file when (path or uri, size, lastModified) is unchanged since the last scan.
- fileHash = hex of SHA-256 over (file size as 8 bytes + first 64 KB + last 64 KB).
- Reconciliation: a new path with a known fileHash updates the existing BookEntity's uri (a move). A known path that disappeared sets isAvailable=false (never delete rows, progress or annotations). Two available paths with the same hash are duplicates.
- Run a scan on app start and when the app returns to the foreground (throttled to once per 5 minutes), plus pull-to-refresh in the library. Show progress in a thin top bar.
- Use a bounded parallelism of 4 for hashing. Log scan duration to the diagnostics logger.

### Acceptance
- [device] Tier A: grant access in emulator settings, then seed; all 9 files appear (passed in AI Studio)
- [device] Duplicate detection shows english.txt and its copy (passed in AI Studio)
- [device] "Move a test file" then rescan: same book, new path, not a new entry (passed in AI Studio)
- [device] Tier B: revoke access, add Download/BookEra-test as a folder, files appear (passed in AI Studio)

## T04 — Metadata and covers
- status: done
- milestone: v0 (AI Studio)
- depends: T03
- fit: ai-studio=yes; dsh=yes
- size: M
- loop-safe: no
- done-in: ai-studio

### Requirements

Create DocumentEngine implementations under engines/ with readMetadata only for now (open() may throw NotImplementedError except where a later prompt implements it):
- engines/epub: parse META-INF/container.xml and the OPF (title, creator, language, calibre:series and series_index, belongs-to-collection, cover image).
- engines/fb2: parse title-info (book-title, author, sequence name/number, lang, coverpage binary). Support .fb2.zip. Detect the XML encoding declaration (UTF-8 and windows-1251 at least).
- engines/docx: docProps/core.xml title and creator; cover = first image if any.
- engines/pdf: title from the file name; cover = page 0 rendered with android.graphics.pdf.PdfRenderer.
- engines/cbz: cover = first image after natural sort.
- engines/txt: title from the file name; detect encoding (UTF-8 with or without BOM, UTF-16 BOM, else try Windows-1256 for Arabic, else Windows-1252).
Cache covers as WebP at max 600 px height in the app's cache directory, keyed by fileHash. Run metadata extraction after scanning, in the background, and update the library as each book finishes. Register all engines in EngineRegistry.

### Acceptance
- [human] EPUB and FB2 samples show real titles, authors and covers (passed in AI Studio)
- [device] PDF and CBZ show a first-page cover (passed in AI Studio)
- [device] arabic-windows1256.txt shows correct Arabic in its preview (passed in AI Studio)

## T05 — Library UI
- status: done
- milestone: v0 (AI Studio)
- depends: T01, T04
- fit: ai-studio=yes; dsh=yes
- size: L
- split: T05a drawer + list/grid + paging; T05b grouping, collections, trash, duplicates
- loop-safe: no
- done-in: ai-studio

### Requirements

Build the library in ui/library/.
- Navigation drawer (navigation rail on screens wider than 600 dp) with: Reading now, Books & documents, Favorites, To read, Have read, Collections, Authors, Series, Formats, Folders, Quotes & notes, Trash, Settings, About.
- Book list with two views (list with cover, title, author, format chip, progress bar; and grid of covers). Paging 3 throughout.
- Top bar: search (title, author, file name), sort menu, view toggle.
- Book long-press or overflow menu: open, mark status, favorite, add to collection, share file, show file location, details, move to trash, restore. Trash only hides the book in BookEra; it never deletes the file.
- Grouped screens (Authors, Series, Formats, Folders) open a filtered list.
- Collections: create, rename, delete; a book can be in several.
- Duplicates: a badge on duplicate books and a "Show duplicates" filter.
- Unavailable books (isAvailable=false) appear greyed with "File not found".
- Empty states for every section, in English and Arabic.
- Format chip colors come from AppThemeTokens.formatBadgePalette.
Tapping a book calls ReaderLauncher.open(fileHash). For now the reader route shows the title and a "Reader coming soon" message.

### Acceptance
- [human] All drawer sections work in both languages; layout mirrors in Arabic (passed in AI Studio)
- [device] Sort, search and the list/grid toggle work (passed in AI Studio)
- [device] Trash and restore work; the file stays on disk (passed in AI Studio)

## T06 — Reflow engine and TXT reader
- status: done
- milestone: v0 (AI Studio)
- depends: T01, T04
- fit: ai-studio=yes; dsh=yes
- size: L
- split: T06a model + ReflowPaginator + unit tests; T06b TXT engine + reader screen + progress
- loop-safe: no
- done-in: ai-studio

### Requirements

Build the reflowable reader foundation.

1) Intermediate book model in engines/model/: BookDocument(units: List<Unit>), Unit(id/href, title, blocks), blocks = Heading(level, spans), Paragraph(spans, alignment, dir), Image(bytes/uri, alt), Table(rows), Footnote(id, blocks), Separator. Spans = bold, italic, underline, link(target), footnoteRef(id), language. Every reflowable engine produces this model; renderers consume it. (Later, the same model will be exported to XHTML for an EPUB renderer.)

2) ReflowPaginator in reader/reflow/: converts a Unit to a Spanned string and paginates it with StaticLayout.Builder on Dispatchers.Default using the current page size, typeface, text size, line spacing, margins, alignment and hyphenation. Use TextDirectionHeuristics.FIRSTSTRONG_LTR per paragraph so Arabic paragraphs lay out RTL inside English books and vice versa. Use BreakStrategy HIGH_QUALITY. Arabic text must never be letter-spaced. Cache page breaks per (unit, settings hash). Map charOffset <-> page in both directions.

3) TXT engine open(): split into units by detected chapter headings (lines like "Chapter 1", "الفصل الأول", or blank-line runs), else into 50 KB units at paragraph boundaries.

4) Reader screen (route reader/{fileHash}): draws pages with Canvas + StaticLayout. Tap left/right thirds to turn pages, centre to show/hide the top and bottom bars. Page turn direction follows the book language (RTL for Arabic) unless the setting overrides it. Horizontal swipe with a slide animation; optional continuous vertical scroll mode. Bottom bar: chapter title, "page X of Y in chapter", total percent, a slider. Top bar: back, TOC, search, bookmarks, settings.

5) Progress: save a Locator (href, charOffset, progression, totalProgression, ~32 chars of text before and after) 1 second after each page change and on pause. On open, restore it; if the font or size changed, the same charOffset must stay on screen.

### Acceptance
- [device] english.txt and arabic.txt open; Arabic pages turn right-to-left (passed in AI Studio)
- [device] Change the font size: the same sentence stays on screen (passed in AI Studio)
- [device] Close and reopen: the book opens at the same place (passed in AI Studio)
- [human] Tashkeel marks are not clipped at the top or bottom of lines (passed in AI Studio)
- [auto] `.\scripts\verify.ps1 -Tests "*Paginator*"` passes (ReflowPaginatorTest exists)

## T07 — FB2 and DOCX readers
- status: done
- milestone: v0 (AI Studio)
- depends: T06
- fit: ai-studio=yes; dsh=yes
- size: L
- split: T07a FB2; T07b DOCX; T07c footnote sheet + page history
- loop-safe: no
- done-in: ai-studio

### Requirements

Implement open() for engines/fb2 and engines/docx, producing BookDocument, rendered by the existing reflow reader.
- FB2: sections become units with nested titles for the TOC, emphasis/strong, epigraphs, poems (verse lines), images from binary, notes body as footnotes, links to notes as footnoteRef.
- DOCX: parse word/document.xml with XmlPullParser (no Apache POI). Paragraph styles Heading1..Heading6 (and outline levels) become headings and build the TOC even if the document has no TOC. Bold, italic, underline, right-to-left paragraphs (w:bidi), tables, inline images from word/media, footnotes from word/footnotes.xml. Split units at Heading 1, or every ~50 KB if there are none.
- Footnotes: tapping a footnote reference opens a bottom sheet with the note text and a "Go to note" action. Do not jump away from the page.
- Page history: following a link or TOC entry pushes the previous Locator; a "Back" chip appears for 10 seconds and the reader's back button returns to it.
- Images are scaled to fit the page width and never split across pages.

### Acceptance
- [device] sample.fb2 and sample.docx open with correct TOC (passed in AI Studio)
- [device] Footnote sheet opens and closes without losing the page (passed in AI Studio)
- [device] Following a TOC entry, then "Back", returns to the previous page (passed in AI Studio)

## T08 — CBZ reader
- status: done
- milestone: v0 (AI Studio)
- depends: T04
- fit: ai-studio=yes; dsh=yes
- size: M
- loop-safe: no
- done-in: ai-studio

### Requirements

Implement open() for engines/cbz as a PAGED document and a paged image reader: natural sort of image names, read pages from the zip without extracting it to disk, pinch-to-zoom and pan, double-tap zoom, paged and continuous vertical modes, a thumbnail strip, RTL page order option for manga. Decode with inSampleSize to the screen size and keep at most 3 decoded pages in memory. Progress uses Locator.page.

### Acceptance
- [device] Pages appear 1, 2, … 12 (not 1, 10, 11, 12, 2) (passed in AI Studio)
- [device] Zoom and RTL order work; memory stays stable while flipping quickly (passed in AI Studio)

## T09 — Reader appearance and fonts
- status: done
- milestone: v0 (AI Studio)
- depends: T06
- fit: ai-studio=yes; dsh=yes
- size: M
- loop-safe: no
- done-in: ai-studio

### Requirements

Add a reader settings bottom sheet:
- Color modes: Day (#FFFFFF/#1A1A1A), Night (#121212/#CFCFCF), Sepia (#F4ECD8/#5B4636), Twilight (#2B2A33/#B8B2A7), Console (#000000/#33FF66). Colors come from AppThemeTokens.readerColorModes.
- Font family (bundled fonts plus imported ones), font size, weight (regular/medium/bold), line spacing, page margins, paragraph indent, paragraph spacing, alignment (start / justify), hyphenation on/off (Latin text only).
- Default alignment for Arabic books is start-aligned.
- Brightness: follow system or manual, with a vertical swipe on the start edge of the page; allow a dimming overlay below the system minimum.
- Screen orientation: auto, portrait, landscape, locked to current.
- Keep screen on while reading. Volume keys turn pages (optional setting).
- Import font: OpenDocument for .ttf/.otf, copy the file into app storage, validate it loads with Typeface, show it in the font list with a preview line in Latin and Arabic, allow removing it.
- Settings apply live and re-paginate without losing the position.

### Acceptance
- [human] All 5 modes look right; Console is green on black (passed in AI Studio)
- [human] An imported font appears and renders (passed in AI Studio)
- [human] Start-edge swipe changes brightness; on Arabic layout the edge is mirrored (passed in AI Studio)

## T10 — Selection, highlights, bookmarks, search
- status: done
- milestone: v0 (AI Studio)
- depends: T06, T07
- fit: ai-studio=yes; dsh=yes
- size: L
- split: T10a selection + highlights + re-anchoring tests; T10b bookmarks, contents panel, search, quotes hub
- loop-safe: no
- done-in: ai-studio (code); dsh (device checks 2026-12-21)
- progress: 2026-12-21 (dsh): the remaining Arabic search device check could not be run by adb: per plan it needs the user's Arabic keyboard, and the only alternative (setting the clipboard from the shell) is unavailable on the emulator image ("No shell command implementation", checked on Nawa_Phone); see docs/evidence/T21b/arabic-search-attempt.txt. Other T10 device checks remain as passed in AI Studio.
- progress: 2026-12-21 (dsh): Arabic search device check completed on Small_Phone (docs/evidence/T10/search.txt): Gboard already had العربية (مصر) / ar_EG and العربية (المغرب) / ar_MA, so the agent enabled the Egypt layout and tapped ك ت ب on the on-screen keyboard, then submitted. Search كتب returned 100 matches with the match highlighted in the vowelled word الْكُتُبِ; Next/Previous and result-row selection worked (1/100 ↔ 2/100). Two points for the user: (1) arabic.txt contains no كَتَبَ — the matched vowelled word is الْكُتُبِ, so the acceptance wording is corrected; (2) before submitting, the panel shows a false "No matches found" while the query is unsearched. T10's other device checks passed in AI Studio, so T10 moves to done; the false-negative UX is a seen issue below.

### Requirements

Add annotation features to the reflow reader:
- Long-press selects a word; drag handles extend the selection across lines and pages (use StaticLayout.getOffsetForHorizontal and getLineForVertical). A floating toolbar offers: 5 highlight colors, Note, Copy, Share, Translate, Dictionary, Search in book, Read aloud from here.
- Translate and Dictionary use Intent.ACTION_PROCESS_TEXT and ACTION_TRANSLATE (show only actions that resolve to an installed app).
- Highlights save AnnotationEntity with start and end Locators including text context. Draw highlights as rounded rectangles behind the text. Tapping a highlight opens edit/delete/change color/note.
- When opening a book, re-anchor every highlight with OpenedDocument.resolve(): first try the stored charOffset, and if the text there does not match, search for textBefore+highlight+textAfter nearby, then in the whole unit. Mark highlights that cannot be found as "orphaned" instead of deleting them.
- Bookmarks: tap the top-end corner of the page to toggle a bookmark ribbon.
- Contents panel with three tabs: Contents, Bookmarks, Quotes & notes for the current book.
- In-book search: results list with context; next/previous; matches highlighted on the page. Arabic search ignores tashkeel and tatweel and treats أ إ آ ا as equal, and ى/ي and ة/ه as equal.
- Global Quotes & notes screen (from the drawer): Paging 3 list of all annotations grouped by book, filter by color and kind, share as text, tap to open the book at that place.

### Acceptance
- [device] Highlight across a page break works and survives a font size change (passed in AI Studio)
- [device] Searching كتب finds the vowelled word in arabic.txt (PASS 2026-12-21 dsh on Small_Phone: 100 matches incl. الْكُتُبِ, highlighted in the results list; the written word كَتَبَ is not in arabic.txt — corrected to الْكُتُبِ; docs/evidence/T10/search.txt, ar-search-results-091529.png/.xml)
- [device] Quotes hub opens the book at the quote (passed in AI Studio)

### Seen issue (2026-12-21, fixed in T30)
While typing in "Search in book" before pressing Search, the panel shows "No matches found" even though matches exist; results only appear after the search button / IME Search is pressed. ReaderScreen.kt:1367-1373 shows reader_search_no_results whenever the query is non-blank and results are empty, while ReaderViewModel.executeSearch() only runs on submit. With كتب typed, the false message appeared while 100 matches existed (docs/evidence/T10/search.txt, ar-search-before-submit-0914.png). Suggested small follow-up: show no-results only after a search ran for the current query, or debounce search-as-you-type. Fixed in T30: "No matches found" is now shown only after a search for the current submitted query has completed with zero results. T10's fixture and evidence are unchanged.

## T11 — Text-to-speech (in-app)
- status: done
- milestone: v0 (AI Studio)
- depends: T06
- fit: ai-studio=yes; dsh=yes
- size: M
- loop-safe: no
- done-in: ai-studio (code); dsh (device checks 2026-12-21)
- progress: 2026-12-20 (dsh): review fixes implemented — voice-selection failure stops with voice_unavailable and shows the install-voice sheet; first enqueue failure sets not-playing speak_failed shown in the mini player; unit-completed listeners are per fileHash; network-required voices are excluded (D1: no network in v1, update check moved to v1.1; decisions.md, T20/T23, About and README aligned). verify PASS (docs/evidence/T11/verify-20261220-152536.txt — 110 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 91 warnings). Device/human checks pending: no emulator connected.
- progress: 2026-12-21 (dsh): device pass on Small_Phone then Nawa_Phone (docs/evidence/T11/speech.txt): EN and AR read aloud open the playback bar with sentence highlight and Pause shown (EN 8/9, AR 2/8); disabling Google TTS reproduces the "Voice data needed" sheet on both (Dismiss / Install voice data), and TTS was re-enabled afterwards. No network voice used. Auto page-follow was not separately timed; actual missing-voice confirmation remains [human].
- progress: 2026-12-21 (dsh): English page auto-follow verified on Small_Phone (docs/evidence/T11/page-follow.txt): with Read aloud running from Chapter 2 page 2 of 3 (EN 8/9), polling showed Chapter 2 page 3/3, Chapter 3 pages 1→2→3, then Chapter 4 page 1 while the playback bar stayed active and the sentence counter advanced; Stop returned to the reader. Audio output was not listened to (the agent cannot hear the emulator). The [device] read-aloud item is now PASS; remaining OPEN is only the [human] actual missing-voice sheet (simulated on both AVDs).
- progress: 2026-12-21 (dsh): the user accepted the missing-voice simulation (sheet text/actions verified on both AVDs; the voice_unavailable path is covered by unit tests) and confirmed T11 can move to done. T11 is done.

### Requirements

Implement SpeechController with android.speech.tts.TextToSpeech, used while the reader is open (no background service yet).
- Split the unit text into sentences (handle Arabic punctuation ، ؟ ؛ and periods). Queue a few sentences ahead.
- Choose the voice language from the book's language, else detect per paragraph (Arabic script vs Latin) and switch voices. A paragraph in Arabic script is read by an Arabic voice when the book's language is not written in that script (2026-12-23).
- Highlight the current sentence on the page and turn pages automatically.
- Mini player bar in the reader: play/pause, previous/next sentence, speed (0.5x–2x), pitch, stop, sleep timer (15/30/60 min, end of chapter).
- If the needed voice is missing, show a sheet explaining how to install it, with a button that opens TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA.
- Request audio focus and pause on focus loss or when headphones are unplugged.
- "Read aloud from here" in the selection toolbar starts from the selection.
- v1 uses on-device voices only: voices with `isNetworkConnectionRequired` are excluded; if no local voice exists, report voice unavailable and show the install-voice sheet.
- A failed voice selection stops with `SpeechState.error = "voice_unavailable"`; a failed first enqueue stops with `"speak_failed"` and the mini player shows a message.
- Unit-completed callbacks are keyed by `fileHash` so stacked readers do not overwrite each other's auto-advance.

### Acceptance
- [auto] verify passes (PASS 2026-12-20: docs/evidence/T11/verify-20261220-152536.txt — 110 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 91 warnings)
- [device] English TXT reads aloud and pages follow the voice (if the emulator has a TTS engine) (PASS 2026-12-21: read-aloud UI on both AVDs — playback bar, Pause/playing state, sentence progression, highlight, no error state; page auto-follow on Small_Phone — Chapter 2 page 2→3, Chapter 3 page 1→2→3, Chapter 4 page 1 while playback stayed active. Audio output was not listened to: the agent cannot hear the emulator. docs/evidence/T11/speech.txt, page-follow.txt, readaloud-page-follow-092505.png)
- [device] Missing-voice sheet appears for Arabic when no Arabic voice exists (PASS by disabling Google TTS on 2026-12-21, both AVDs: docs/evidence/T11/speech.txt; TTS re-enabled afterwards)
- [human] The Arabic missing-voice sheet appears; also covers the new voice_unavailable case (PASS 2026-12-21: sheet captured by simulation on both AVDs and accepted by the user; no physical missing-voice device was used — docs/evidence/T11/speech.txt)

## T12 — Backup, About and stabilization
- status: done
- milestone: v0 (AI Studio)
- depends: T01–T11
- fit: ai-studio=yes; dsh=yes
- size: L
- split: T12a backup/restore + round-trip test; T12b About + stabilization + tests
- loop-safe: no
- done-in: ai-studio; device checks claude-code in T21b (2026-12-19); T12 reopen dsh (2026-12-20/21)
- progress: 2026-12-20 (dsh): reopened and fixed — GPLv3 LICENSE + app/src/main/assets/gpl-3.0.txt bundled, About reads the asset and lists Pdfium/PDFium/Readium/Coil truthfully; AboutLicenseTest added; verify PASS (docs/evidence/T12/verify-20261220-133133.txt); jar tf on the debug APK lists assets/gpl-3.0.txt. 2026-12-21 (dsh): About and full GPLv3 dialog (top to end, Close) verified on Small_Phone and Nawa_Phone (docs/evidence/T12/about-license.txt); final full verify PASS (docs/evidence/T21b/verify-20261221-084701.txt — 115 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 91 warnings).

### Requirements

1) Backup & restore in Settings:
- Export: CreateDocument "BookEra-backup-YYYY-MM-DD.zip" containing backup.json (schemaVersion, app version, export date, reading progress, annotations, collections and links, book list with fileHash, title, author, status, favorite) and settings.json (DataStore values), plus imported fonts.
- Import: OpenDocument, validate schemaVersion, show a summary, then merge by fileHash. On conflicts keep the newer updatedAt. Never duplicate annotations (match on fileHash + locator + text).
2) About: version, GPLv3 notice with a link to the license text bundled in assets, open-source library list with their licenses.
3) Stabilization pass: make sure no file I/O, hashing, parsing or pagination runs on the main thread (enable StrictMode in debug), handle corrupted files with a friendly error screen, handle a book whose file disappears while open, and add tests for: hash reconciliation, encoding detection, Arabic search normalization, Locator resolve() after a text edit, backup round-trip.

### Acceptance
- [device] Export, uninstall, reinstall, import: progress and highlights come back (PASS 2026-12-19 T21b: docs/evidence/T21b/quotes-after-import.xml, reader-resumed-after-import.png; re-verified 2026-12-21 on Small_Phone + Nawa_Phone: docs/evidence/T25/roundtrip.txt)
- [device] A corrupted EPUB shows an error screen, not a crash (PASS 2026-12-19 T21b: docs/evidence/T21b/bad-epub-error.png; re-verified 2026-12-21 both AVDs: docs/evidence/T25/roundtrip.txt)
- [auto] StrictMode shows no main-thread disk access while scrolling the library (PASS 2026-12-19 T21b after fixes; recaptured 2026-12-21 on both AVDs: 0 lines / 0 bytes — docs/evidence/T21b/strictmode.txt)

## T21 — Handoff clean-up and verification (first local task)
- status: done
- milestone: v1.0
- depends: T00–T12
- fit: ai-studio=no (local build); dsh=yes
- size: M
- split: T21a build + identity clean-up; T21b device verification of open items
- progress: 2026-12-20 (dsh): T21a r4 moved DebugMediaPlaybackService into src/debug + debug manifest and added a no-op release bridge; assembleRelease passes and release manifest/classes contain no debug service (docs/evidence/T21a/release-manifest-check.txt). T12 reopened 2026-12-20: GPLv3 LICENSE + asset, truthful About, license/library tests. T21b device checks 2026-12-19 (claude-code): corrupted EPUB, backup round trip, open-with FB2, StrictMode (docs/evidence/T21b/).
- progress: 2026-12-21 (dsh): both AVDs exercised sequentially, Small_Phone first then Nawa_Phone (same 720x1280 / 320dpi Android 16 profile). StrictMode recaptured in the library: 0 lines / 0 bytes on both, no FATAL (docs/evidence/T21b/strictmode.txt). Device checks now PASS on both: About/license (T12/about-license.txt), debug playback foreground service start + dumpsys (T21a/debug-service.txt), backup roundtrip + bad EPUB (T25/roundtrip.txt), Open With rotation/snackbar (T15/open-with.txt), EN/AR read-aloud UI + simulated missing-voice sheet (T11/speech.txt), 360dp chrome EN/AR (T27/device-notes.txt). T11 English page auto-follow was also verified on Small_Phone (docs/evidence/T11/page-follow.txt). T12, T26, T25, T15 and T10 are done; T15/T25/T10 carry three seen-issue notes for the user. T21 stays doing: the T21b search check is now PASS (2026-12-21 after enabling Gboard العربية (مصر) on Small_Phone; docs/evidence/T10/search.txt; fixture word corrected to الْكُتُبِ); still OPEN are the actual missing-voice sheet (simulated only) and T27 screenshot review.
- progress: 2026-12-21 (dsh): user accepted the simulated missing-voice check for T11 and reported reviewing the T27 screenshots with no issues; both human items are closed. T21 is done. T15's PDF content-URI check is skipped by user decision; T15's stacked-reader error-card issue is fixed in T28.
- loop-safe: no
- done-in: dsh

### Goal
Turn the AI Studio export into a clean local project that builds with gradlew.bat, then confirm on the emulator the items AI Studio couldn't.

### Requirements
- Build: `.\scripts\verify.ps1` passes (assembleDebug + all unit tests + contract guard). Fix only what the local toolchain needs.
- Identity: change `namespace` from `com.example` to `app.bookera` and `applicationId` from `com.aistudio.bookera.kqztxm` to `app.bookera`; move `com/example/MainActivity.kt` to `app/bookera/MainActivity.kt`; replace `import com.example.R` / `com.example.BuildConfig` everywhere (main and test); delete `com/example/ui/theme/*` (unused) and the template example tests.
- Remove AI Studio-only build parts: secrets plugin + `secrets {}` block, google-services plugin + `googleServices {}` block and import, unused catalog entries (Firebase, camera, Retrofit/OkHttp/Moshi, play-services-location, accompanist, credentials, googleid), `metadata.json`, `.env.example`, the release `signingConfig` that reads env vars (T20 adds proper signing).
- Debug-only: move `DebugMediaPlaybackService` to `app/src/debug/` (+ debug manifest); keep PdfiumDebugScreen/ReadiumEpubDebugScreen only if still useful, else delete.
- Privacy: set `android:allowBackup="false"` (offline product; no cloud backup of progress/highlights) and drop the backup rule XMLs, or restrict them; record the choice in decisions.md.
- Replace `runBlocking` in PdfOpenedDocument/CBZ `close()` with a non-blocking close (e.g. close on Dispatchers.IO from the caller's scope) so closing the reader can't freeze the UI.
- Device verification (emulator): the four open checks of T10–T12 and T15.

### Acceptance
- [auto] `.\scripts\verify.ps1` exits 0 (PASS 2026-12-21: docs/evidence/T21b/verify-20261221-084701.txt — 115 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 91 warnings)
- [auto] `git grep -n "com.example" -- app/src` returns nothing (PASS 2026-12-21: no matches)
- [device] `.\scripts\run-app.ps1 -NoBuild` (or device.ps1 -Install -Launch): app opens; seed test library; library shows the samples (PASS 2026-12-21 on both AVDs: onboarding, seeded libraries and bad.epub captured in docs/evidence/T25/roundtrip.txt and docs/evidence/T27/device-notes.txt)
- [device] Corrupted EPUB: `adb push` a truncated .epub to /sdcard/Download/BookEra-test/, rescan, open → error screen, no FATAL in `device.ps1 -Logcat` (PASS 2026-12-21 on both AVDs: docs/evidence/T25/roundtrip.txt; bad-epub-error-080113.png, nawa-bad-epub-error-082510.png)
- [device] Backup: export → `adb uninstall app.bookera` → reinstall → import → progress and highlights restored (UI dump) (PASS 2026-12-21 on both AVDs: docs/evidence/T25/roundtrip.txt — see the cross-device placeholder note)
- [device] Open with: `device.ps1 -OpenUri` with a sample file (content URI via the Files app) opens the reader (PASS 2026-12-21 on both AVDs: docs/evidence/T15/open-with.txt — FB2 content URI, invalid-file snackbar, Files-app chooser)
- [device] StrictMode: `adb logcat -d -s StrictMode` while scrolling the library shows no disk-read/write violations on main (PASS 2026-12-21 on both AVDs: 0 lines / 0 bytes, no FATAL — docs/evidence/T21b/strictmode.txt)
- [human] Search كتب in arabic.txt finds the vowelled word (PASS 2026-12-21 dsh on Small_Phone: enabled Gboard العربية (مصر), typed كتب on the on-screen keyboard, submitted → 100 matches incl. الْكُتُبِ; note the fixture has no كَتَبَ — the matched vowelled word is الْكُتُبِ; docs/evidence/T10/search.txt)
- [human] Read-aloud on arabic.txt without an Arabic voice shows the install-voice sheet (PASS 2026-12-21: reproduced by disabling Google TTS on both AVDs; the user accepted the simulation — docs/evidence/T11/speech.txt)

## T22a — Split ReaderViewModel
- status: done
- milestone: v1.0
- depends: T21
- fit: ai-studio=yes; dsh=yes
- size: L
- loop-safe: no
- done-in: claude-code
- progress: 2026-12-20 (dsh): rescoped from T22. Baseline after T27: verify PASS (docs/evidence/T27/verify-20261220-155546.txt — 115 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 91 warnings); line counts: ReaderViewModel.kt 2,706, ReaderScreen.kt 1,506, ReflowCanvasViewer.kt 922, ReaderAnnotationComponents.kt 905; ReaderSettingsSheet.kt is 826 and stays outside this split.
- progress: 2026-12-22 (claude-code): split into 12 files, the largest 650 lines; verify PASS (docs/evidence/T22a/verify-20261222-151741.txt — 172 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 94 warnings). Open: the device check, done once together with T22b.
- progress: 2026-12-23 (claude-code): device check PASS, covered with T22b (docs/evidence/T22b/). verify PASS (docs/evidence/T13a/verify-20261223-092018.txt — 195 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 93 warnings).

### Goal
`ui/screens/reader/ReaderViewModel.kt` (2,706 lines) is too large; split its responsibilities so later tasks (PDF, EPUB, TTS service) touch small files.

### Requirements
- Extract collaborators without behavior change: load (open/close/engines), navigation (pages, TOC, history), annotations (selection, highlights, bookmarks), search, speech bridge, settings bridge. ReaderViewModel keeps UI state and delegates.
- No public API change for ReaderScreen; all existing reader tests keep passing unchanged.
- Target ~800 lines per file; collaborators stay under `ui/screens/reader/`.

### Acceptance
- [auto] `.\scripts\verify.ps1` exits 0 with no fewer than the 115-test baseline and the same 1 allowlisted skip
- [auto] ReaderViewModel and its new collaborators are each ~800 lines or less
- [device] Open a TXT, an FB2 and a CBZ; page, highlight, search, read aloud still work (covered once together with T22b)

## T22b — Split ReaderScreen and viewer components
- status: done
- milestone: v1.0
- depends: T22a, T27
- fit: ai-studio=yes; dsh=yes
- size: L
- loop-safe: no
- done-in: claude-code
- progress: 2026-12-20 (dsh): rescoped from T22 after T27; baseline after T27: verify PASS (docs/evidence/T27/verify-20261220-155546.txt — 115 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 91 warnings); line counts: ReaderScreen.kt 1,506, ReflowCanvasViewer.kt 922, ReaderAnnotationComponents.kt 905.
- progress: 2026-12-22 (claude-code): split into 10 files, the largest 709 lines; verify PASS (docs/evidence/T22b/verify-20261222-152556.txt — 172 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 94 warnings). Open: the device check, which also covers T22a.
- progress: 2026-12-23 (claude-code): device check PASS for TXT, FB2 and CBZ (docs/evidence/T22b/); two older faults found and fixed: empty search previews, and Arabic paragraphs read by the English voice in books marked English. verify PASS (docs/evidence/T13a/verify-20261223-092018.txt — 195 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 93 warnings).

### Goal
Split `ReaderScreen.kt`, `ReflowCanvasViewer.kt` and `ReaderAnnotationComponents.kt` so the reader UI files stay near 800 lines and later tasks touch small files.

### Requirements
- Split by responsibility without behavior change; keep existing test tags, callbacks and UI behavior intact.
- Target ~800 lines per file; extracted files stay under `ui/screens/reader/`.
- Do not change `core/contracts/` or the ReaderViewModel API beyond what T22a leaves.

### Acceptance
- [auto] `.\scripts\verify.ps1` exits 0 with no fewer than the 115-test baseline and the same 1 allowlisted skip
- [auto] No T22b file or newly extracted file is larger than ~800 lines
- [device] Open a TXT, an FB2 and a CBZ; page, highlight, search, read aloud still work

## T13 — PDF reader (PdfiumAndroid)
- status: doing
- milestone: v1.0
- depends: T06, T10, T22a, T22b, T27, T35
- fit: ai-studio=spike (prebuilt native AAR, probe A); dsh=yes
- size: L
- split: T13a render + zoom + thumbnails; T13b text selection + highlights + search; T13c crop + two-page split
- loop-safe: no
- done-in:
- progress: 2026-12-23 (claude-code): T13a code done (PDFium engine, outline, password card, page grid); verify PASS, device check PASS 2026-12-23, human check with real PDFs open. See docs/tasks/T13a-pdf-rendering.md. T13b code done (text selection, highlights, search in PDFs); verify PASS, device check PASS 2026-12-23, human check with real PDFs open. See docs/tasks/T13b-pdf-text.md. T13c code done (margin crop, two-page split, auto crop); verify PASS, device check PASS 2026-12-26 on emulator-5554 with a generated cover + three two-page scans PDF (auto crop 8/9/9/26, split and turning both ways, continuous scroll, reopen at the same half), human check with a real scanned two-page PDF open. Device finding: the single whole-book crop also cuts full-bleed covers; split keeps both covers whole. See docs/tasks/T13c-crop-split.md.

### Goal
Full PDF reading through DocumentEngine with PdfiumAndroid (io.legere:pdfiumandroid).

### Current state (from AI Studio)
`engines/pdf/PdfDocumentEngine.kt` renders pages with Android's PdfRenderer (no text: search returns empty, no selection). `PdfiumDebugScreen.kt` proved PdfiumAndroid 2.0.3 builds and renders. Replace PdfRenderer inside the engine; keep the DocumentEngine contract.

### Requirements
- Page rendering on a background dispatcher, pinch zoom, double-tap zoom, thumbnail grid.
- Text selection from character boxes; highlights stored as Locator.page + normalized rectangles (0..1) in the annotation; search with result rectangles.
- Margin crop (auto-detect + manual sliders) saved per book; two-page split for scanned spreads.
- Keep at most 3 rendered pages in memory; close PdfDocument on exit.
- Check extracted text order on real Arabic PDFs; handle password-protected and very tall pages.

### Acceptance
- [auto] `gradlew assembleDebug` succeeds; PDF engine unit tests pass (Locator round-trip)
- [device] sample.pdf opens; page 3 renders; search finds a known word (UI tree shows result count)
- [device] A highlight survives closing and reopening the book
- [human] Crop and split look right on a scanned two-page PDF

## T14 — EPUB reader (Readium)
- status: doing
- milestone: v1.0
- depends: T06, T10, T22a, T22b
- fit: ai-studio=spike (View/Fragment library, probe B); dsh=yes
- size: L
- split: T14a navigator + RTL + progress; T14b decorations (highlights) + search
- loop-safe: no
- done-in:
- progress: 2026-12-26 (dsh): T14a done — route rule/probe, Readium 3.4.0 loader, locator/font/preferences mapping, navigator in Compose, settings/theme, RTL, persisted progress and route, backup/migration; verify PASS (256 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 95 warnings); device PASS 2026-12-26 on emulator-5554 with sample.epub and the new Arabic EPUB (TOC navigation, reopen, RTL page turn, night theme, nested TOC jump). T14b followed. See docs/tasks/T14a-readium-navigator.md.
- progress: 2026-12-26 (dsh): T14b done — Readium selection highlight/note toolbar, Decoration API highlights/underlines, paired start/end locators, quote jump and non-destructive orphan marking, bookmark toggle/list, Readium search with Arabic normalization and the shared search UI/panel; verify PASS (283 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 95 warnings); device PASS on emulator-5554 with sample.epub and the new Arabic EPUB (selection/highlight/note, reopen, quote and bookmark jump, English search jump, Arabic normalized search, RTL highlight, font switch preserving highlights, then restored Literata/Night). Open: only the T14 [human] highlights/fonts check. See docs/tasks/T14b-readium-decorations.md.

### Goal
EPUB 2/3 reflowable and fixed layout through the Readium Kotlin toolkit behind DocumentEngine.

### Current state (from AI Studio) and decision
EPUB already opens through BookEra's own parser (`EpubXhtmlParser` → BookModel → ReflowPaginator). It handles simple books but not tables, complex CSS, SVG or fixed layout. `ReadiumEpubDebugScreen.kt` proved Readium 3.4.0 builds. Decided 2026-12-22: keep the own parser and use Readium only for complex and fixed-layout books.

### Requirements
- First define and test the rule that sends a book to Readium. A book with saved positions or highlights never switches reader unless they carry over.
- EpubNavigatorFragment hosted in Compose; reader settings (font, size, theme modes) mapped to Readium preferences; imported fonts via @font-face.
- RTL page progression for Arabic books; Locator conversion both ways (Readium locator ↔ BookEra Locator with text context).
- Highlights via the Decoration API; search.

### Acceptance
- [device] sample.epub opens; TOC navigation works; reopening restores the page
- [device] An Arabic EPUB turns pages right-to-left
- [human] Highlights and fonts look right

## T15 — "Open with BookEra" intent filters
- status: done
- milestone: v1.0
- depends: T03
- fit: ai-studio=spike (manifest, probe C); dsh=yes
- size: S
- loop-safe: no
- done-in: ai-studio (initial); dsh (fixes + device checks 2026-12-21)
- progress: 2026-12-20 (dsh): review fixes implemented — a refused persistable grant opens the book transiently without indexing a broken row; pending intent survives rotation/recreation; failed Open With shows a snackbar; leaving a stacked reader keeps the remaining reader's active hash; verify PASS (docs/evidence/T15/verify-20261220-151521.txt — 106 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 91 warnings). Device checks pending: no emulator connected.
- progress: 2026-12-21 (dsh): device checks done on Small_Phone and Nawa_Phone (docs/evidence/T15/open-with.txt): FB2 content URI rotated to landscape opens the reader; unsupported content URI shows the "Couldn't open this file" snackbar; content URI via am start works (optional content URI check covered with FB2; PDF URI not separately run); Files-app chooser PASS (2026-12-19 T21b). Stacked-reader back is covered by BookEraAppOpenWithTest (Robolectric), not repeated on the emulator. T15 done (the optional PDF content-URI variant was not separately run).

### Goal
Files shared or opened from other apps (Telegram, WhatsApp, Files, email) open in BookEra.

### Requirements
- ACTION_VIEW and ACTION_SEND for every supported MIME type (+ application/octet-stream with extension check), content and file schemes.
- Hash the incoming file, add it to the library (or match an existing hash), open it in the reader.

### Acceptance
- [auto] verify passes (PASS 2026-12-20: docs/evidence/T15/verify-20261220-151521.txt — 106 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 91 warnings)
- [device] Open an FB2 from Files, rotate before it loads, and it still opens (PASS 2026-12-21 both AVDs via external FB2 content URI + rotation: docs/evidence/T15/open-with.txt; open-with-fb2-rotated-075734.png, nawa-open-with-fb2-rotated-083551.png; Files-app chooser verified 2026-12-19 T21b)
- [device] Opening an invalid file shows the snackbar (PASS 2026-12-21 on both AVDs: open-with-invalid-snackbar-075759.png, nawa-open-with-invalid-snackbar-083530.png; docs/evidence/T15/open-with.txt)
- [device] `adb shell am start -a android.intent.action.VIEW -d <content-uri> -t application/pdf` opens the reader (SKIPPED 2026-12-21: user accepted not running the optional PDF content URI; VIEW content-URI handling was exercised with FB2 and an invalid file on both AVDs — docs/evidence/T15/open-with.txt)
- [device] Opening from the Files app offers BookEra (PASS 2026-12-19 T21b: docs/evidence/T21b/open-with-chooser.png, open-with-reader.png)
- [device] A reader stacked over another reader: back returns to the first reader and keeps its active hash (PASS by Robolectric BookEraAppOpenWithTest "external open from reader stacks a second reader and back returns to the first book"; not repeated on the emulator 2026-12-21)

### Seen issue (2026-12-21, fixed in T28)
When a corrupt EPUB is opened via VIEW while another reader is already open, the error card's "Back to library" called onNavigateBack() (ReaderScreen.kt:444-447), which popped the stacked reader and returned to the previous book, not the library. Seen once during T21b setup on Nawa_Phone; no crash. User chose fix (a): the button now goes to the library root. Fixed in T28 (ReaderScreen + BookEraApp + Robolectric case in BookEraAppOpenWithTest; device check on Small_Phone in docs/evidence/T28/device-notes.txt).

## T16 — Multi-document ReaderActivity
- status: todo
- milestone: v1.1+
- depends: T06
- fit: ai-studio=no (second activity); dsh=yes
- size: M
- loop-safe: no
- done-in:

### Goal
Each open book gets its own task in Recents and works in split-screen.

### Requirements
- ReaderActivity with documentLaunchMode="intoExisting", one task per book via data URI bookera://open/<fileHash>, TaskDescription with the book title; at most 5 open books.
- Swap the ReaderLauncher implementation only; no UI changes elsewhere.

### Acceptance
- [device] Opening two books shows two entries in Recents (`adb shell dumpsys activity recents`)
- [device] Split-screen with two books works

## T17 — Background TTS service (Media3)
- status: doing
- milestone: v1.0
- depends: T11
- fit: ai-studio=spike (foreground service); dsh=yes
- size: M
- loop-safe: no
- done-in:
- progress: 2026-12-26 (dsh): Media3 implementation done — SimpleBasePlayer over DefaultSpeechController, MediaSessionService with notification/lock-screen controls, wake lock only while speaking, existing audio focus reused, service-host start guard, reader no longer pauses on ON_STOP; 11 new tests. Focused *Speech* 24 tests PASS; full verify PASS (294 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 107 warnings) — docs/evidence/T17/verify-20261226-145315.txt, verify-20261226-150055.txt.
- progress: 2026-12-26 (dsh): device checks on Small_Phone (Android 16) PASS — screen-off playback continued across chapters for 28 s with wake lock/focus/service; notification and lock-screen pause/resume; Stop tears down session, service, notification, wake lock and focus. Android 16 media-card swipe only hides the card (notification record/FGS/session remain, no Dismiss affordance), so dismissal teardown is the Media3 deleteIntent → stop path, the same path verified via Stop, and is recorded as a platform limitation. Guest framework Watchdog crash loop recovered with a temporary tmpAdbCmds ACL block + adb reboot; ACL restored at 16:10, no code change. See docs/evidence/T17/device-notes.txt and t17-*.png/txt.
- progress: 2026-12-26 (dsh): [human] open — Arabic voice reads with correct language switching. T17 stays doing until the user's listen check; all code, automatic and device items are done.
- progress: 2026-12-27 (dsh): T23c real-book TTS evidence — a real Arabic chapter spoke with `ar-xa-x-arz-local` (AR chip, media session/foreground service, clean stop) and a bilingual FB2 switched `en-US` → `ar` in one session (docs/evidence/T23/arabic-qa.md); the [human] listening check is still open and T17 stays doing.

### Goal
Read-aloud continues with the screen off, with notification and lock-screen controls.

### Requirements
- Media3 MediaSessionService with a player wrapping TextToSpeech; foregroundServiceType="mediaPlayback" + permissions; notification and lock-screen controls; audio focus.
- Swap the SpeechController implementation only.

### Acceptance
- [device] Reading continues with the screen off; notification controls pause/resume
- [human] Arabic voice reads with correct language switching

## T18 — OpenReadEra native engine (NDK)
- status: todo
- milestone: v1.1+
- depends: T06, T13
- fit: ai-studio=no (C/C++); dsh=yes
- size: L
- split: T18a NDK build of the engine + JNI smoke test; T18b MOBI/AZW3; T18c DjVu; T18d DOC/RTF/ODT/CHM
- loop-safe: no
- done-in:

### Goal
MOBI, AZW3, DjVu, DOC, RTF, ODT and CHM through ReadEra's GPL engine.

### Requirements
- Get the OpenReadEra source (support@readera.org), confirm its GPL version, build with the NDK (arm64-v8a, armeabi-v7a, x86_64 for the emulator).
- Wrap each format family in a DocumentEngine; register in EngineRegistry.

### Acceptance
- [auto] Native build succeeds for all ABIs
- [device] A MOBI and a DjVu sample open and keep progress

## T19 — CBR support
- status: todo
- milestone: v1.1+
- depends: T08
- fit: ai-studio=yes; dsh=yes
- size: S
- loop-safe: no
- done-in:

### Goal
Comic archives in RAR format open like CBZ.

### Requirements
- RAR reading with a Java library (check license compatibility with GPLv3 first); reuse the CBZ reader.

### Acceptance
- [device] A CBR sample opens with natural page order

## T20 — Release
- status: doing
- milestone: v1.0
- depends: T20a and T20b on T23; T20c on T24
- split: T20a shrinking, signing setup, permissions; T20b benchmark, 16 KB, upgrade test, store texts; T20c publish on GitHub
- progress: 2026-12-23 (claude-code): the automatic GitHub release was set up early at the user's request (`.github/workflows/release.yml`, steps for the owner in `docs/releasing.md`). A `v*` tag builds, signs and publishes the APK. Still open: the user's signing key and the three GitHub secrets; no tag has been pushed. README, changelog and screenshots written. 2026-12-27 (dsh): T20a release hardening implemented and checked locally. R8 code + resource shrinking with explicit Pdfium JNI and Readium WebView keep rules: unsigned release APK 41,137,929 → 23,640,474 bytes (42.5% smaller), mapping 91,312,248 bytes; `aapt2 dump permissions` has only the six app permissions (with `READ_EXTERNAL_STORAGE` maxSdk 32) plus the AndroidX signature permission, no INTERNET/ACCESS_NETWORK_STATE; the `release.yml` build job now fails on any permission outside that allowlist and uploads `mapping.txt`; `release-compare.yml` reruns on release-build PRs. QA copy (debug-signed, not distributable) installed over debug with data kept; every format, Readium decorations/search/contents/notes, background read-aloud notification, About/GPLv3, Settings, scan and backup export/import worked; no FATAL/ANR. verify PASS (docs/evidence/T20/t20a-verify-20261227-124803.txt — 314 tests, 0 failures, 0 errors, 1 allowlisted skip; lint 0 errors, 102 warnings); evidence in docs/evidence/T20/t20a-release-smoke.md. CI on `5d5519b` green: Release dry run 52093011519 success (testDebugUnitTest + lintDebug + assembleRelease, BUILD SUCCESSFUL in 10m 13s, permission allowlist gate passed, unsigned artifact 21,121,150 bytes), two-build Linux compare 52093011543 `IDENTICAL` (`fa07e910…`, 569 entries), Android checks 52093011510 passed; first Release run 52091137419 had failed on a 15 s wall-clock timeout in `ReadiumReaderViewModelTest` beside R8, so the wait was widened to 60 s (logic unchanged) and `release.yml` gained `workflow_dispatch` (docs/evidence/T20/t20a-release-compare.md, docs/tasks/T20a-release-hardening.md). Still open for T20a: owner signing key + two backups + three GitHub secrets + signed release build. T20b started (benchmark build type, 10k-book benchmark protocol, fastlane texts); T20c not started. 2026-12-30 (claude-code): T20b benchmark, 16 KB gap record and fastlane screenshots finished. 10,000-book benchmark in a separate `benchmark` build (`app.bookera.benchmark`, R8-shrunk, debug-signed, own app data) on `Small_Phone`/`emulator-5554` (Android 16, x86_64, 720x1280, 4096 B pages): 7-book baseline vs 10,007 books — full fresh scan ≈45.9 s (warm page cache), cold start median 704 → 828 ms, warm 138 → 233 ms, scroll 49.4 % → 53.1 % janky frames, PSS 50 → 82 MB, search `benchmark` ≈0.6–0.8 s; 10k folder and benchmark app removed, real app's 7-book library/progress unchanged before and after (docs/evidence/T20/t20b-benchmark.md). 16 KB: `zipalign -c -P 16` passes, all 64-bit .so are 16 KB aligned, 32-bit pdfium libs are 4 KB, but installed images are 4 KB only — the device run stays open for the user to supply a `ps16k` image (docs/evidence/T20/t20b-16kb-pagesize-check.md). Fastlane texts (within Play limits; Arabic name `بوك إيرا`) and 7 en-US + 6 ar phone screenshots from the QA release build complete (docs/evidence/T20/t20b-fastlane-check.md; upgrade check from 2026-12-27 in t20b-upgrade-check.md). verify PASS (docs/evidence/T20/verify-20261230-142116.txt — 314 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 102 warnings). The original emulator state was wiped/reused by another session, so the benchmark/screenshots ran on a rebuilt 7-book library; T20b stays open until the 16 KB image run and the [human] approvals, T20c not started. 2027-01-01 (claude-code): T20b 16 KB runtime check PASS on a new dedicated `BookEra_16k` AVD (`system-images;android-36;google_apis_playstore_ps16k;x86_64` installed after the user's OK; `getconf PAGE_SIZE` = 16384) with the 1.0.0 release QA copy (debug-signed from `5ed403e`, no release key touched): 5 fixtures scanned, EPUB EN, EPUB AR (RTL), PDF (PDFium), TXT, FB2 and read-aloud start worked, crash buffer empty, `jniPdfium: Init FPDF library` logged; `zipalign -c -P 16` passes on the 1.0.0 QA copy; 64-bit .so are 16 KB aligned, 32-bit pdfium 4 KB (docs/evidence/T20/t20b-16kb-pagesize-check.md, t20b-16kb-*.png, t20b-16kb-smoke-info.txt). At the user's request an extra API 30 smoke ran on Tinydroid v0.11.5 (third-party PolyForm Noncommercial compat layer, no kernel so it cannot test 16 KB): same five formats passed with the debug build, no crashes (docs/evidence/T20/t20b-tinydroid-api30-smoke.md). AVD and Tinydroid stopped; `Small_Phone`/`Nawa_Phone` untouched; no tag/release. T20b still open only for the [human] approvals (benchmark/store text review, physical 16 KB device + Play pre-launch report, audible read-aloud), T20c not started.
- fit: ai-studio=no (signing, benchmarks); dsh=yes
- size: M
- loop-safe: no
- done-in:

### Goal
A signed, shrunk, benchmarked APK published on GitHub Releases.

### Requirements
- T20a: R8 shrinking with keep rules for native libraries; release signing with a key the user creates, stores and backs up twice (never the agent); remove unused permissions. The build stays reproducible.
- T20b: macrobenchmark with a 10,000-book library (emulator numbers are for comparison only); run on a 16 KB emulator image if the user provides one; install over the previous build and keep progress, highlights and settings; fastlane texts and screenshots in English and Arabic.
- T20c: tag, one signed universal APK, SHA-256 checksum, changelog in both languages, known limits, install steps for unregistered apps if the user has not verified. Per-ABI APKs only if size becomes a problem.
- The user decides on Android developer verification before T20c.

### Acceptance
- [auto] `gradlew assembleRelease` succeeds (signing config provided by the user)
- [device] The shrunk release APK installs and opens every supported format; an upgrade install keeps user data
- [human] Benchmark numbers recorded in docs/evidence/T20
- [human] Every item of the release gate in `docs/plans/2026-12-22-release-plan.md` is checked
- [human] The user approves publishing

## T23 — Release readiness (polish and safety)
- status: doing
- milestone: v1.0
- depends: T13, T14, T17
- fit: ai-studio=no (local); dsh=yes
- size: M
- split: T23b accessibility; T23c Arabic QA fixes; T23d privacy statement + icon
- loop-safe: no
- done-in:
- progress: 2026-12-27 (dsh): T23b accessibility done for code, automatic and device checks. Content descriptions audited on the running emulator: library 12/12 clickable/long-clickable nodes labelled, reader 6/6, 0 missing (docs/evidence/T23/t23b-device-notes.txt, t23b-device-ui-audit.txt); TalkBack order on library and reader chrome (traversal groups + indices, selection toolbar included); 200% font scale covered by Robolectric tests plus an emulator spot check (library and reader, no clipped text, `font_scale` restored to 1.0); WCAG AA contrast asserted for all five reader modes, both shell themes, top-bar tokens and format badges. verify PASS (docs/evidence/T23/t23b-verify-20261227-084310.txt — 307 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 107 warnings). 2026-12-27 (dsh): T23c real-book Arabic QA. Issues were listed first in docs/evidence/T23/arabic-qa.md (QA-01..QA-10) before any code change, from a reading session on Kalila wa Dimna, Tabaia al-Istibdad and the Gutenberg Tribute (EPUB + TXT) plus the bilingual FB2 fixture used for TTS switching. QA-01..QA-03 fixed and device-verified: Readium RTL bar now mirrors the own reader (left = Next, right = Previous, slider 0 % at right; UI dump exposes Next/Previous), hidden-chrome status-bar icons are dark on the reader background and the theme default is restored when leaving the reader, and the shared contents tabs show the full "Quotes & notes" label at 360 dp in both routes (t23c-fix-* evidence). QA-04..QA-09 deferred with reasons (Read aloud in Readium is T17 scope, cover/TOC fallback/TXT structure, selection toolbar by design, own-reader translucency) and QA-10 recorded as not a defect. Real Arabic TTS (ar-xa-x-arz-local, AR chip, media session/foreground service, clean stop) and an English→Arabic language switch were recorded (t23c-tts-* evidence). verify PASS (docs/evidence/T23/t23c-verify-20261227-105323.txt — 307 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 107 warnings). Emulator restored: Day theme, 18 sp, Start alignment, hide_error_dialogs removed, TTS stopped, library foreground (t23c-env-restore.txt). Open: [human] Arabic QA list, Arabic voice/listening, TalkBack walk-through, home-screen icon, T23d privacy/icon/Arabic name/contact/licences; T23 stays doing. 2026-12-27 (dsh): T23d privacy statement, Arabic name, launcher icon and complete licence list implemented and verified. About now groups 18 libraries (Media3, jsoup and DataStore external protobuf added), lists all 7 bundled fonts with version/copyright/OFL, opens an all-libraries dialog with the full 212-row runtime list, and bundles the Apache 2.0, BSD 3-Clause, MIT, SIL OFL 1.1 and GPLv2 + Classpath Exception texts; privacy wording and the GitHub Issues contact are in About and both READMEs; Arabic app name and About title are `بوك إيرا` / `حول بوك إيرا`; the adaptive launcher icon is a vector redraw with a monochrome layer and regenerated legacy/round PNGs; OpenDyslexic is the upstream SIL OFL 1.1 OTF. verify PASS (docs/evidence/T23/t23d-verify-20261227-114752.txt — 314 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 102 warnings). Device checks on emulator-5554 covered About, all five licence dialogs, the all-libraries dialog to its last row, Arabic About/drawer, the new icon on home screen/app drawer, and final-APK sanity (t23d-* evidence); emulator restored to library/English. Open: [human] approval of privacy wording/contact, Arabic name and icon on the home screen (light/dark/themed); the Arabic launcher label under a system Arabic locale was not directly verified.

T23a (offline crash report) moved to T34 on 2026-12-22.

### Goal
Everything a public v1 needs besides features.

### Requirements
- Accessibility: content descriptions on all icon buttons, TalkBack order on library and reader chrome, 200% font scale without clipping, WCAG AA contrast for text in all 5 reader modes and both shell themes.
- Arabic QA: fix the issues found in a reading session with 2–3 real Arabic books (RTL paging, tashkeel clipping, justification, search, TTS language switching); list them in docs/evidence/T23/arabic-qa.md first.
- Privacy statement in About (both languages): no data collected, no network access, files never copied, and read-aloud uses only on-device voices; the same text in README.
- Final launcher icon (adaptive, monochrome for themed icons) replacing the AI Studio-generated image; app name "BookEra" / "عصر الكتاب" (chosen by the user on 2026-12-31).
- Complete the list of library and font licences in About.

### Acceptance
- [auto] `.\scripts\verify.ps1` exits 0
- [device] UI dump of library and reader: every clickable icon has a content description
- [human] TalkBack walk-through of open book → turn page → highlight works
- [human] Arabic QA list resolved or deferred with reasons
- [human] Icon looks right on the home screen (light, dark, themed)

## T24 — Real-phone round
- status: todo
- milestone: v1.0
- depends: T23, T20a, T20b
- fit: ai-studio=no (hardware); dsh=yes (agent drives adb, user handles the phone)
- size: S
- loop-safe: no
- done-in:

### Goal
Confirm on a real phone what the emulator can't show.

### Requirements
- Install the signed, shrunk release-candidate APK (not a debug build) on at least one mid-range phone (Android 10+; ideally one Android 8–9 device for minSdk 26).
- Scan a real library (several hundred files incl. Telegram/WhatsApp downloads); time the first scan and a rescan.
- "Open with BookEra" from Telegram, WhatsApp, Files and a browser download.
- Read-aloud with the screen off for 15 min (after T17), Arabic and English voices.
- Battery and heat during 30 min of reading; memory while flipping a 500-page PDF and a large CBZ.
- Rotation, split-screen, dark mode, Arabic system language.
- Fix and retest every blocker before T20c.

### Acceptance
- [device] `device.ps1 -Logcat` after each scenario: no FATAL/ANR
- [human] Results table in docs/evidence/T24/phone-round.md (scenario, phone, result, issue link)
- [human] All blockers fixed or moved to v1.1 with the user's OK

## T25 — Bounded input and honest partial import
- status: done
- milestone: v1.0
- depends: T21
- fit: ai-studio=no (local); dsh=yes
- size: M
- split: bounded reads + font importer (T25a); backup limits, collision-safe font restore and partial import reporting (T25b)
- loop-safe: no
- done-in: dsh
- progress: 2026-12-20 (dsh): bounded ZIP/EPUB/DOCX/CBZ reads, backup font limits, collision-safe font restore and partial import reporting implemented; verify PASS (docs/evidence/T25/verify-20261220-142027.txt). Device checks pending: no emulator connected.
- progress: 2026-12-21 (dsh): device checks on Small_Phone then Nawa_Phone (docs/evidence/T25/roundtrip.txt): Small same-device uninstall/reinstall import restored 0 new books, 3 progress records and 1 annotation; reader resumed Chapter 2 page 2 of 3 and the yellow highlight on "normalize" (page 3) came back; bad.epub error card shown, no crash. Nawa cross-device import restored 3 progress + 1 annotation for english; the 4 Small-generated ZIP fixtures (DOCX/EPUB/CBZ/bad EPUB) whose hashes differ on Nawa came back as unavailable backup:// placeholders (expected merge-by-hash behaviour), and Nawa's own roundtrip preserved the progress and highlight. T25 done; placeholder wording noted below for the user.

### Goal
A compressed archive or crafted backup cannot exhaust memory, and an import that restores only part of the data says so instead of claiming success.

### Requirements
- `InputStream.readBounded(maxBytes)` and `BookTooLargeException`; 64 MB per entry and 512 MB cumulative per book open; route ZipSourceHelper, CBZ, EPUB, DOCX and font import through it.
- Reader maps `BookTooLargeException` to the error screen with "File too large to open" in both languages.
- Backup import allows at most 50 fonts and 200 MB total, rejecting the whole archive while reading.
- Font restore writes a temp file, validates it, never overwrites or deletes an existing font, returns the id actually used, and settings remap the active font to it.
- Partial import reports `partial` and `failedParts` ("fonts", "settings"); the UI shows "Partially restored: …" in both languages.

### Acceptance
- [auto] verify passes (PASS 2026-12-20: docs/evidence/T25/verify-20261220-142027.txt — 100 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 90 warnings; final verify at current HEAD 2026-12-21: docs/evidence/T21b/verify-20261221-084701.txt — 115 tests, 0 failures, 1 allowlisted skip, lint 0 errors, 91 warnings)
- [device] Backup round trip still passes; repeat the T21b steps (PASS 2026-12-21 on both AVDs: docs/evidence/T25/roundtrip.txt; Small_Phone same-device roundtrip and Nawa_Phone cross-device + own roundtrip; see the cross-device placeholder note in the same file)
- [device] A corrupted EPUB still shows the error screen (PASS 2026-12-21 on both AVDs: bad-epub-error-080113.png/.xml, nawa-bad-epub-error-082510.png/.xml; no crash — docs/evidence/T25/roundtrip.txt)

### Seen issue (2026-12-21, not fixed; for user decision)
Cross-device backup import counts unavailable `backup://` placeholders as "restored books" in the snackbar ("Restored 4 books, 3 progress records, 1 annotations, 0 collections") and shows them in the library as 0-byte / "File not found" rows. This is the designed merge-by-hash behaviour when a backed-up file hash is absent on the target device (BackupManager.kt:336-354; BookReconciler.kt:190), and no progress/annotation data is lost. Details in docs/evidence/T25/roundtrip.txt. Suggested follow-up: count only matched books in the message and/or label placeholders more clearly. Awaiting user decision.

## T26 — A gate that can fail
- status: done
- milestone: v1.0
- depends: T12, T21a
- fit: ai-studio=no (local); dsh=yes
- size: M
- loop-safe: no
- done-in: dsh
- progress: 2026-12-20 (dsh): verify.ps1 now runs lintDebug by default, parses TEST-*.xml and prints tests/failures/errors/skipped, and exits 1 on skipped tests missing from scripts/known-skips.txt; the 12 lint errors were fixed, SettingsRepositoryTest's Windows skip is allowlisted (and noted for Linux runs under T20), schema export was enabled and the real 3→4 migration fixture replaced the made-up one. verify PASS (docs/evidence/T26/verify-20261220-135759.txt, verify-20261220-135918.txt — 83 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 90 warnings). 2026-12-21 (dsh): manual skip-gate check re-run and recorded (docs/evidence/T26/skip-gate.txt): a temporary @Ignore on AboutLicenseTest made verify exit 1 with the unallowlisted skip listed; reverted, full verify PASS (docs/evidence/T21b/verify-20261221-084701.txt — 115 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 91 warnings).

### Goal
Make `verify.ps1` a gate that can actually fail: lint errors, skipped tests and test counts must be visible and enforce a non-zero exit.

### Requirements
- Run `lintDebug` by default; keep `-NoLint` for quick loops; fix the 12 existing lint errors.
- Parse `TEST-*.xml`, print `tests / failures / errors / skipped`, and exit 1 on skipped tests not listed in `scripts/known-skips.txt` (format `Class#method — reason`).
- Try once to make `SettingsRepositoryTest` pass on Windows; if it still fails, keep the skip, allowlist it and add a T20 note to run on Linux before release.
- Turn on Room schema export and test the real v3→v4 migration using the actual v3 CREATE TABLE statements from git history.
- Update the `-Lint` mention in AGENTS.md / CLAUDE.md to the new default.

### Acceptance
- [auto] `verify.ps1` exits 0, prints the counts, and reports 0 lint errors (PASS 2026-12-20: docs/evidence/T26/verify-20261220-135918.txt — 83 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 90 warnings; re-passed 2026-12-21 with 115 tests in docs/evidence/T21b/verify-20261221-084701.txt)
- [auto] Adding a temporary `@Ignore` makes it exit 1 (PASS 2026-12-21: docs/evidence/T26/skip-gate.txt + verify-20261221-084428.txt; reverted afterwards)

## T27 — First-contact chrome at 360dp
- status: done
- milestone: v1.0
- depends: T21a, T21b
- fit: ai-studio=no (local); dsh=yes
- size: M
- loop-safe: no
- done-in: dsh
- progress: 2026-12-20 (dsh): compact library title shortened to "All books"/"كل الكتب"; compact reader top bar wraps the book title over two lines, uses a solid scrim, and moves TOC/read aloud/search/bookmarks/settings into the overflow menu (five icons stay at >=480dp); selection toolbar sits below the top bar and keeps Note visible while swatches scroll. verify PASS (docs/evidence/T27/verify-20261220-155546.txt — 115 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 91 warnings). Device screenshots/UI dumps and human review pending: no emulator connected.
- progress: 2026-12-21 (dsh): EN + AR 360dp capture on Small_Phone then Nawa_Phone (both 720x1280 @ 320dpi, same Android 16 profile; docs/evidence/T27/device-notes.txt): library titles "All books"/"كل الكتب" fully visible; library and reader overflow menus fully on-screen; long reader title wraps over two lines with full text under a solid top-bar scrim; selection toolbar sits below the top bar with all swatches + Note/Copy/Share/Dictionary/Search in book reachable; AR layouts mirror correctly. Both devices behaved identically (only data state differed). T27 remains doing until the user reviews the screenshots.
- progress: 2026-12-21 (dsh): the user reviewed the T27 screenshots and found no issues; T27 is done.

### Goal
At a 360dp phone width, the library title, reader title and selection toolbar are readable and reachable without clipping or overlap.

### Requirements
- Library: shorter section title ("All books"/"كل الكتب") and secondary actions (sort, view, refresh) in an overflow menu below 480dp; keep the icon row on wide screens.
- Reader: compact top bar wraps the book title over two lines, drops the unit subtitle (shown in the bottom bar), and moves TOC, read aloud, search, bookmarks and settings into the overflow menu.
- Reader top bar is a solid scrim instead of 96% alpha over the page text.
- Selection toolbar is positioned below the measured top bar (or below the status bar when the bars are hidden); swatches scroll so Note and the other actions stay unclipped.
- Strings in both languages; start/end only.

### Acceptance
- [auto] verify passes (PASS 2026-12-20: docs/evidence/T27/verify-20261220-155546.txt — 115 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 91 warnings; re-passed 2026-12-21: docs/evidence/T21b/verify-20261221-084701.txt)
- [device] EN + AR screenshots and UI dumps at 360dp in docs/evidence/T27/ (PASS 2026-12-21 on Small_Phone + Nawa_Phone: docs/evidence/T27/device-notes.txt lists the screenshot/dump pairs for library, overflow, reader, long title and selection toolbar)
- [human] Review the 360dp screenshots and UI dumps (PASS 2026-12-21: user reviewed the screenshots and found no issues — see docs/evidence/T27/device-notes.txt)

## T28 — Error card "Back to library" returns to the library root
- status: done
- milestone: v1.0
- depends: T15
- fit: ai-studio=no (local follow-up); dsh=yes
- size: S
- loop-safe: no
- done-in: dsh
- progress: 2026-12-21 (dsh): user chose fix (a). ReaderScreen gained `onBackToLibrary: () -> Unit = onNavigateBack` and only the error card calls it; BookEraApp passes a navigation to `BookEraRoute.Library` with `popUpTo(start, inclusive = false)` + `launchSingleTop`, so every stacked reader is cleared. The top-bar back still pops one level and keeps the remaining reader's active hash. Added the Robolectric case "error card back to library clears the stacked reader and returns to the library" in BookEraAppOpenWithTest (open Alpha, external VIEW of a corrupt EPUB, error card, click Back to library, alpha item visible and active hash null, error card/canvas gone). Focused run PASS (3/3); full verify PASS: docs/evidence/T28/verify-20261221-100320.txt — 116 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 92 warnings. Device check on Small_Phone PASS (docs/evidence/T28/device-notes.txt). No contract or dependency change.
- progress: 2026-12-21 (dsh): the device pass also exposed a separate issue on the transient (non-persistable content URI) external-open path; recorded under "Follow-up" below and reported to the user. Not fixed in T28.

### Goal
Tapping "Back to library" on the reader's corrupt/unreadable error card lands on the library root, never on a previously stacked reader; the button label and the behaviour agree.

### Requirements
- The error card's "Back to library" button navigates to the library root and clears the reader back stack, including a stacked reader opened by an external VIEW.
- The normal top-bar back keeps its existing behaviour (pop one reader; a stacked reader remains with its active hash).
- Add a Robolectric regression test in BookEraAppOpenWithTest that opens a reader, stacks a corrupt external EPUB through VIEW, and proves the error-card button lands on the library root.

### Acceptance
- [auto] verify passes (PASS 2026-12-21: docs/evidence/T28/verify-20261221-100320.txt — 116 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 92 warnings; focused BookEraAppOpenWithTest 3/3 in docs/evidence/T28/verify-20261221-095754.txt)
- [device] With an English reader open, VIEW a corrupt EPUB, see the error card, tap "Back to library", and land on the library root, not the previous reader (PASS 2026-12-21 Small_Phone: docs/evidence/T28/device-notes.txt; error-card-stacked-final-101019.png, library-after-error-back-101025.png, back-to-library-result-100930.png)

### Follow-up observed (2026-12-21, fixed in T29)
Opening the same corrupt EPUB through a non-persistable MediaStore content URI takes the transient reader path and does not show the error card: the UI shows a blank reader titled "bad" with "Chapter 1: Foundations" / "Page 1 of 1 in chapter" / 0%. The truncated ZIP's readable prefix is accepted by the streaming ZipInputStream path (the file:// path uses ZipFile and rejects it). One top-bar Back from that screen goes straight to the library, so the previous reader is not beneath it; the transient branch navigates with `launchSingleTop = true` (BookEraApp.kt:353). Evidence: docs/evidence/T28/followup-transient-content-uri-blank-reader-095953.png, followup-transient-content-uri-blank-reader2-100015.png, followup-transient-content-uri-back-one-tap-100251.png and docs/evidence/T28/device-notes.txt. Fixed in T29: the streaming path now validates streamed archives through a bounded temp file and ZipFile, and transient external opens stack instead of replacing the open reader. No code was changed for it in T28; see T29 for the fix and its evidence.

## T29 — Reject truncated streamed archives and stack transient external readers
- status: done
- milestone: v1.0
- depends: T28
- fit: ai-studio=no (local follow-up); dsh=yes
- size: S
- loop-safe: no
- done-in: claude-code
- progress: 2026-12-21 (dsh): fixed both parts of the T28 follow-up, as approved by the user. `ZipSourceHelper.isValidZipArchive` now copies a content-URI stream to a temp file in `context.cacheDir` bounded by `BoundedRead.MAX_BOOK_BYTES` (cleaned up in `finally`; `BookTooLargeException` still propagates) and validates it with `ZipFile`, so a truncated archive without its central directory is rejected on the transient path exactly like the local `file://` path. Removed `launchSingleTop = true` from the transient external-open navigation in `BookEraApp` so it stacks over an open reader; the top-bar back returns to the previous reader and its active hash. Added `ZipSourceHelperTest` cases for a valid and a truncated remote ZIP, and a `BookEraAppOpenWithTest` case using an injected `takePersistableReadPermission = { _, _ -> false }` that opens Alpha, delivers a corrupt content URI, sees the error card, verifies no library row was added, and one Back restores Alpha. Focused runs PASS (ZipSourceHelperTest 4/4, BookEraAppOpenWithTest 4/4); full verify PASS: docs/evidence/T29/verify-20261221-144706.txt — 119 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 92 warnings. Device check pending: the user's emulator was in use when this landed, so no adb/device command was run. No contract or dependency change.
- progress: 2026-12-23 (claude-code): device check PASS (docs/evidence/T29/). verify PASS (docs/evidence/T13a/verify-20261223-092018.txt — 195 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 93 warnings).

### Goal
A corrupt or truncated book opened through a non-persistable content URI shows the reader's error card instead of a blank reader, and a transient external open stacks over an open reader instead of replacing it.

### Requirements
- Reject truncated/corrupt streamed archives through the content-URI path with the error card, while preserving bounded reads and the existing local-file validation.
- Transient external opens stack over an open reader; the top-bar back returns to the previous reader and its active hash. The error-card "Back to library" button still goes to the library root.
- Add regression tests: a truncated remote ZIP is rejected; a corrupt transient content URI shows the error card and keeps the previous reader beneath; a valid transient archive path still works.

### Acceptance
- [auto] verify passes (PASS 2026-12-21: docs/evidence/T29/verify-20261221-144706.txt — 119 tests, 0 failures, 0 errors, 1 allowlisted skip; lint 0 errors, 92 warnings; focused ZipSourceHelperTest 4/4 and BookEraAppOpenWithTest 4/4)
- [device] PASS (2026-12-23, Small_Phone): with a TXT open at page 2, a damaged EPUB opened through a MediaStore content URI showed the error card, and Back returned to page 2; a valid EPUB also stacked and Back returned. Evidence: docs/evidence/T29/.
- [human] Confirm the error card and Back behaviour on a free emulator/device.

### Notes for the agent
- Root cause and the original device evidence are recorded under T28's follow-up and `docs/evidence/T28/` (followup-transient-content-uri-*.png).
- `ShadowContentResolver.takePersistableUriPermission` always succeeds under Robolectric, so the UI test injects a false permission grant through `BookEraApp`'s defaulted `takePersistableReadPermission` hook.

## T30 — Typed-tashkeel search toggle and pre-submit "No matches found" fix
- status: done
- milestone: v1.0
- depends: T10
- fit: ai-studio=no (local follow-up); dsh=yes
- size: M
- loop-safe: no
- done-in: claude-code
- progress: 2026-12-21 (dsh): implemented the user-approved hybrid option. Default search is unchanged (ignores tashkeel/tatweel and keeps the Arabic letter folds); with the new session-only "Match typed tashkeel" switch ON, a query that contains tashkeel requires every typed mark (by count) on its base-letter cluster, while untyped text marks remain wildcards and substring matching is preserved. Unvowelled or tatweel-only queries stay broad even with the switch ON. The switch is off by default and appears only for Arabic content or a query containing Arabic script; changing it re-runs an already submitted query immediately and leaves an edited, unsubmitted query alone. Hints explain when to type tashkeel (ON) or that tashkeel is ignored (OFF). "No matches found" now appears only after a search for the exact submitted query completes with zero results, fixing the T10 false negative while typing before submit. Wired through an optional `SearchOptionsAware` side interface in `domain/reader` (no `core/contracts/` change), implemented by the TXT/EPUB/DOCX/FB2 engines; PDF/CBZ already return no search results and the search UI is reflowable-only. Added `ArabicTashkeelSearchFixture` (minimal pairs, separate from T10's fixture) with 4 pure tests (broad default, typed marks/wildcards, letter folding, raw offsets) and 2 Compose UI tests (toggle visibility, labels/state, hints, re-run on toggle, no pre-submit no-results, post-submit no-results). Focused runs PASS (`ArabicTashkeelSearchTest` 4/4, `ReflowAnnotationsAndSearchTest` 7/7); full verify PASS: docs/evidence/T30/verify-20261221-151405.txt — 125 tests, 0 failures, 0 errors, 1 allowlisted skip; lint 0 errors, 92 warnings. Device/human checks pending while the user's emulator is in use; no adb/device command was run. No contract or dependency change.
- progress: 2026-12-23 (claude-code): device check PASS (docs/evidence/T30/). verify PASS (docs/evidence/T13a/verify-20261223-092018.txt — 195 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 93 warnings).

### Goal
A reader searching an Arabic book can require the tashkeel they typed without changing default search, and never sees a false "No matches found" while typing before submitting.

### Requirements
- Default search stays unchanged: it ignores tashkeel/tatweel and keeps the Arabic letter folds (أ إ آ ٱ→ا, ى→ي, ة→ه). An unvowelled or tatweel-only query remains broad even with the toggle ON.
- Add a session-only "Match typed tashkeel" switch to the search panel, default OFF, shown only for Arabic content or a query containing Arabic script; it is not persisted.
- With the switch ON and tashkeel typed in the query: match normalized/folded base letters plus every typed mark on its base-letter cluster, untyped text marks allowed, tatweel stripped, and substring matching kept (`كَتَبَ` matches inside `وَكَتَبَ` and `كَتَبَتْ`). Typed marks are required by count (`كُتُبٌ` matches only `كُتُبٌ`, while `كُتُب` matches `كُتُبٌ` and `الْكُتُبِ`). This is not a whole-word or clitic-aware search.
- Changing the switch re-runs an already submitted query immediately; editing the query without submitting does not start a search.
- "No matches found" appears only after a search for the currently submitted query has completed with zero results; never before submit or while a search is running.
- Show one hint when the switch is ON with a non-blank query that has no tashkeel ("Type tashkeel to narrow"), and another when it is OFF with a query that has tashkeel ("Tashkeel is ignored…").
- Keep T10's fixture and evidence untouched; no `core/contracts/` change, no new dependencies, no network.

### Acceptance
- [auto] verify passes (PASS 2026-12-21: docs/evidence/T30/verify-20261221-151405.txt — 125 tests, 0 failures, 0 errors, 1 allowlisted skip; lint 0 errors, 92 warnings).
- [auto] Typed-tashkeel fixture tests and search-panel UI tests pass (PASS: `ArabicTashkeelSearchTest` 4/4; focused `ReflowAnnotationsAndSearchTest` 7/7).
- [device] PASS (2026-12-23, Small_Phone; docs/evidence/T30/device-search.txt). In arabic.txt the switch is off by default and nothing says "No matches found" before submit. The vowelled الْكُتُبِ gave 100 results (the display limit) with the switch off, 91 with it on (the file has exactly 91), and 100 again when turned off. Both hints appeared in the right states. english.txt showed no switch until an Arabic query was entered. Queries were pasted, because adb cannot type Arabic.
- [human] Confirm the switch and hint wording and behaviour in English and Arabic, and that the T10 false "No matches found" before submit is gone.

### Notes for the agent
- The new fixture is `app/src/test/java/app/bookera/domain/reader/ArabicTashkeelSearchFixture.kt`; tests are `ArabicTashkeelSearchTest.kt` and `ReflowAnnotationsAndSearchTest.kt`. T10's fixture and `docs/evidence/T10/` were not changed.
- `SearchOptionsAware` is a `domain/reader` side interface so the frozen `DocumentEngine` contract did not change. Engines without it still use `search(query)`; the search panel is only reachable on reflowable books.
- `ReaderViewModel.searchRequestId` drops stale results when Search is closed or a newer search starts. A submitted query re-runs on toggle only when `searchSubmittedQuery == searchQuery.trim()`; "No matches found" uses the same condition plus `!isSearching` and an empty result list.
- At 360dp the top bar keeps Search in the overflow menu; the UI tests open Search through `reader_overflow_button` and advance the test dispatcher between ViewModel-driven state changes and Compose assertions.

## T31 — Voices & engines directory (Phase 1)
- status: done
- milestone: v1.0
- depends: T11
- fit: ai-studio=no (local follow-up); dsh=yes
- size: M
- loop-safe: no
- done-in: claude-code
- progress: 2026-12-21 (dsh): implemented the user-approved Phase 1 Voices & engines directory; no network, permission, dependency, D1 or `core/contracts/` change. A full-screen dialog reachable from Settings → Read aloud, the reader overflow menu, the reader settings sheet, and the read-aloud mini player's tuning panel shows the current engine, installed engines when more than one, counts and grouped lists of Arabic/local/network voices with per-voice local/network badges, and states that read-aloud uses local voices only. It opens system TTS settings (with an accessibility-settings fallback) or the existing install-voice-data intent, and lists Google Text-to-Speech, eSpeak NG and SherpaTTS as third-party options with user-tapped links and an explicit no-download/no-endorsement/no-superiority note. The shared `TtsCatalogInspector` now backs both the directory and the diagnostics TTS card (log strings unchanged); the installed-engine picker is deferred until a clean device probe. T11's missing-voice flow is unchanged. Focused runs PASS (`TtsCatalogTest` 5/5, `VoicesAndEnginesDialogTest` 7/7); full verify PASS: docs/evidence/T31/verify-20261221-160216.txt — 138 tests, 0 failures, 0 errors, 1 allowlisted skip; lint 0 errors, 93 warnings. One unrelated full-run flake (`ReaderErrorHandlingTest` About license-dialog wait) passed focused (6/6) and on the clean full rerun. Follow-up (2026-12-22, dsh): a first device pass on emulator-5554 found that Google TTS reports 473 voices here, so listing every non-Arabic voice pushed the third-party directory to the end of the dialog (measured ~100 swipes). Other local and network-required voice groups now start collapsed behind a Show voices/Hide voices toggle while Arabic voices stay expanded; focused `VoicesAndEnginesDialogTest` 8/8 and full verify PASS: docs/evidence/T31/verify-20261222-082513.txt — 139 tests, 0 failures, 0 errors, 1 allowlisted skip; lint 0 errors, 93 warnings. Device pass confirmed the Settings → Read aloud entry, live engine/counts/Arabic voices, system TTS settings launch, install-voice-data intent launch (Google TTS routes that intent to Google Voice Typing settings on this image), and the eSpeak link opening F-Droid in Chrome; the third-party directory was reachable only after scrolling through all 473 voices before this fix. Remaining device checks paused when the emulator stopped: post-fix dialog, other entry points, active read-aloud, Arabic RTL, larger screen and remaining links.
- progress: 2026-12-23 (claude-code): remaining device checks PASS (docs/evidence/T31/). verify PASS (docs/evidence/T13a/verify-20261223-092018.txt — 195 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 93 warnings).

### Goal
A reader can see which TTS engine and voices their device has, reach system settings to change engines or install voice data, and find honest third-party alternatives, without BookEra downloading or installing anything.

### Requirements
- Add a Voices & engines dialog (not a new route, so active read-aloud is not paused by navigation) reachable from Settings, the reader overflow menu, the reader settings sheet, and the read-aloud mini player's tuning panel.
- Show the current engine (label and package), installed engines when more than one, local and Arabic voice counts and grouped lists with per-voice local/network badges, and a statement that read-aloud uses local voices only; network-required voices are listed for reference.
- Provide buttons for system TTS settings (with fallback) and the existing install-voice-data action, with inline failure feedback.
- Show an honest third-party list: Google Text-to-Speech (proprietary baseline), eSpeak NG (GPLv3+, ~9 MiB, no permissions, Android 5+, 100+ languages including Arabic, formant synthesis, not as natural or smooth, offline after install), and SherpaTTS (GPLv3, Android 10+, ~88 MiB, first-launch voice download from Hugging Face, offline after setup, F-Droid non-free-network anti-feature). Links open only on user tap; state that BookEra does not download, install or endorse them and does not claim they are better than Google Text-to-Speech.
- No installed-engine picker in Phase 1; no network, INTERNET permission, dependency, D1 or `core/contracts/` change; no in-app voice downloads; T11 missing-voice flow unchanged.
- Voice Phase 2 (voice packs/in-app downloads, D1 amendment) is gated to v1.1 and not implemented.
- All user text in English and Arabic; colours from app theme tokens; no "beats Google TTS" claim.

### Acceptance
- [auto] verify passes (PASS 2026-12-22: docs/evidence/T31/verify-20261222-082513.txt — 139 tests, 0 failures, 0 errors, 1 allowlisted skip; lint 0 errors, 93 warnings; earlier 2026-12-21 run: docs/evidence/T31/verify-20261221-160216.txt — 138 tests, 0 failures, 0 errors, 1 allowlisted skip; lint 0 errors, 93 warnings).
- [auto] Focused tests pass (PASS: `TtsCatalogTest` 5/5, `VoicesAndEnginesDialogTest` 8/8; reader wiring covered by `SpeechControllerAndReaderTtsTest` and `ReaderSettingsAndControlsTest`).
- [device] PASS (2026-12-22 and 2026-12-23 on emulator-5554; evidence in docs/evidence/T31/): Settings → Read aloud → Voices & engines opens the dialog at 360x640dp outside system bars; the current engine (`com.google.android.tts`, 473 voices: 284 local, 9 Arabic, 189 network), Arabic voices and local/network badges load; Open system TTS settings opens Android's Text-to-speech output screen; Install voice data fires the existing `ACTION_INSTALL_TTS_DATA` intent (Google TTS routes it to Google Voice Typing settings on this image); the eSpeak F-Droid link opens the F-Droid page in Chrome; returning from system screens or the browser preserves the dialog. Pre-fix, the third-party directory required scrolling through all 473 voices, which motivated the collapsed non-Arabic groups. PASS after the fix (2026-12-23): the third-party list is one swipe away; the dialog opens from the reader menu, the settings sheet and the mini player; reading aloud went on under the open dialog; the Google Play and Sherpa links opened their apps; Arabic right-to-left and a large screen (800x1280dp) look right. On wide screens the reader has no overflow menu, so the entry is in the settings sheet and the mini player there. Installed-engines >1/default badge could not be exercised because only `com.google.android.tts` is installed.
- [human] Confirm the third-party facts/wording and the no-download/no-endorsement promise; confirm links only open on tap; run the listening test; decide whether the installed-engine picker is wanted after the device probe; decide whether the install-voice-data handler (Voice Typing on Google TTS) is acceptable or should be relabelled.

### Notes for the agent
- New files: `data/speech/TtsCatalog.kt` (models, grouping, shared inspector), `data/speech/TtsSettingsLauncher.kt` (user-tapped intents), `ui/screens/speech/VoicesAndEnginesDialog.kt`; tests in `TtsCatalogTest.kt` and `VoicesAndEnginesDialogTest.kt`.
- The system settings action `com.android.settings.TTS_SETTINGS` has no public SDK constant; the accessibility settings action is the fallback. The 2026-12-22 probe confirmed the dialog is not under system bars at 360x640dp and the system-settings and install-data intents resolve on this image; OEM builds still need their own check.
- `DiagnosticsViewModel` now uses the shared `TtsCatalogInspector`; its TTS log strings and order are unchanged and its tests pass.
- The emulator was no longer running when the 2026-12-22 session resumed; it was not started or stopped (AGENTS.md). Remaining T31 device checks and the T29/T30 device checks need the user's emulator running again.
- Voice Phase 2 (voice packs, in-app downloads and the D1 amendment) needs the user's listening test and explicit approval before implementation.

## T32 — Tests that can be trusted
- status: done
- milestone: v1.0
- depends: T26
- fit: ai-studio=no (local); dsh=yes
- size: M
- loop-safe: no
- done-in: claude-code

### Goal
The same code gives the same test result every time, on Windows and on Linux.

### Requirements
- Find the cause of the two intermittent failures in `ReaderErrorHandlingTest` (licence dialog, 30 s wait; transient content URI, 5 s wait) and fix it; raising the timeout alone is not a fix.
- `verify.ps1` gets a switch that forces tests to run instead of using cached results.
- GitHub Actions on Linux: debug build, unit tests, lint. Ask the user before adding the workflow.
- `SettingsRepositoryTest` runs and passes on Linux; its Windows skip stays allowlisted.
- Set `versionName` to 0.5.0; `versionCode` always increases.

### Acceptance
- [auto] 10 forced full test runs in a row pass on Windows (evidence in docs/evidence/T32)
- [auto] The Linux workflow passes
- [auto] `.\scripts\verify.ps1` exits 0

## T33 — Bounded memory in long reading sessions
- status: done
- milestone: v1.0
- depends: T25, T32
- fit: ai-studio=no (local); dsh=yes
- size: M
- loop-safe: no
- done-in: claude-code
- progress: 2026-12-23 (claude-code): both device checks PASS (docs/evidence/T33/); two faults found and fixed, see docs/tasks/T33-bounded-memory.md. verify PASS (docs/evidence/T13a/verify-20261223-092018.txt — 195 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 93 warnings).

### Goal
Long comics and image-heavy EPUBs can be read for hours without an error or running out of memory.

### Requirements
- Comics from content URIs: repeated reads of a page (paging back, bounds, thumbnails) do not use up the 512 MB per-open budget.
- EPUB: opened chapters and their image bytes are evicted from `cachedUnits`; search does not keep every chapter in memory.
- Both problems were found by reading the code: reproduce each with a failing test first. If one can't be reproduced, report that instead of changing code.
- Keep the 64 MB per-entry limit and the protection against malicious archives.

### Acceptance
- [auto] The new regression tests fail before the fix and pass after it; verify exits 0
- [device] Paging back and forth through a large comic opened from a content URI shows no "File too large to open"
- [device] An image-heavy EPUB can be read and searched to the end without a crash

## T34 — Crash report, links and voice engines
- status: done
- milestone: v1.0
- depends: T31, T32
- fit: ai-studio=no (local); dsh=yes
- size: M
- loop-safe: no
- done-in: claude-code
- progress: 2026-12-23 (claude-code): both device checks PASS (docs/evidence/T34/); two drawer faults found and fixed. Open: the human check with a second voice engine. verify PASS (docs/evidence/T13a/verify-20261223-092018.txt — 195 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 93 warnings).

### Goal
Problems can be reported offline, links in books work, and installed voice engines are visible.

### Requirements
- Offline crash report (was T23a): an uncaught-exception handler saves the last crash (stack trace, app version, device, Android version; no file names or book text) to app storage; the error screen and Settings → About show "Copy crash report". No network.
- http, https, mailto and tel links in books open in another app after the user taps and confirms; show a message when no app can open them. BookEra itself makes no network call.
- Check whether text-to-speech engines other than Google's are hidden on Android 11+; if so, add the `TTS_SERVICE` query to the manifest.
- All text in English and Arabic.

### Acceptance
- [auto] Tests for crash-report redaction and external links pass; verify exits 0
- [device] Force a test crash in a debug build → relaunch → "Copy crash report" puts the report on the clipboard
- [device] A web link in a book opens the browser after confirmation
- [human] A second installed voice engine appears in Voices & engines

## T35 — F-Droid feasibility check
- status: doing
- milestone: v1.0
- depends: T32
- fit: ai-studio=no (local); dsh=yes
- size: S
- loop-safe: no
- done-in:
- progress: 2026-12-22 (claude-code): licence list and build comparison are saved in docs/evidence/T35; the two Linux release APKs are identical. Open: the user posts the F-Droid question and chooses what to do with the OpenDyslexic font. 2026-12-27 (dsh): T23d closes the licence-list gaps — OpenDyslexic is now the upstream SIL OFL 1.1 OTF, all 7 fonts are listed in About, the full 212-row runtime list is in About, and the missing Apache/BSD/MIT/OFL/GPLv2+CPE licence texts are bundled (docs/tasks/T23d-privacy-icon.md). The F-Droid question remains open for the user.

### Goal
Know before T13 whether F-Droid can accept the PDF library, and what the build needs.

### Requirements
- Draft a question to F-Droid about PdfiumAndroid 2.0.3, whose `libpdfium.so` comes prebuilt from bblanchon/pdfium-binaries. The user reviews and posts it.
- List every runtime dependency and bundled font with its licence and check GPLv3 compatibility.
- Build the unsigned release APK twice on Linux and compare; list the differences.
- If the library is refused, compare building PDFium from source, MuPDF (licence check first) and a later F-Droid release; the user chooses.
- If there is no answer by the end of T22b, T13 goes ahead behind `DocumentEngine` and F-Droid stays at risk.

### Acceptance
- [auto] Licence list and build comparison saved in docs/evidence/T35
- [human] The question is posted, and the answer or the chosen fallback is recorded in decisions.md

## T36 — Publish on F-Droid
- status: todo
- milestone: v1.0.x
- depends: T20c, T35
- fit: ai-studio=no (local); dsh=yes
- size: M
- loop-safe: no
- done-in:

### Goal
People can install and update BookEra from F-Droid.

### Requirements
- Submit when the app has proven users, or from about 2027-06-21 (6 months after the public repo was created).
- Reproducible build with the developer's signature if possible; otherwise explain that switching channels needs a reinstall.
- The agent prepares the metadata; the user submits the request.

### Acceptance
- [auto] `fdroid lint` and `fdroid build` succeed
- [human] BookEra is listed on F-Droid and installs on a phone
