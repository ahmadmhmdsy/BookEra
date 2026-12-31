# T13b — PDF text selection, highlights and search

- blueprint: docs/blueprint/tasks.md#t13
- depends: T13a
- size: L
- loop-safe: no

Status 2026-12-23: in progress.

## Goal
Select, highlight and search the text of a PDF. Crop and two-page split are T13c.

## Requirements
- Text selection from character boxes.
- Highlights stored as `Locator.page` plus normalized rectangles (0..1) in the annotation.
- Search with result rectangles, including Arabic.

## Design
- `domain/reader/PageText.kt`: optional side interface `PageTextProvider`. `PageText` holds the text of one page and one box per character (0..1, top-left origin). It turns a text range into rectangles and a point into a character. `PageTextBuilder` cleans PDFium's characters: a line break becomes one space, a hyphen at a line end joins the word, control characters are dropped, and presentation forms (Arabic letter shapes, Latin ligatures) become plain letters.
- `PdfFile.pageText(index)` reads characters one by one, so text and boxes cannot drift apart. Page coordinates go through PDFium's own page-to-screen mapping, so rotated and cropped pages work.
- `PdfOpenedDocument` implements `PageTextProvider` and `SearchOptionsAware`. The lock is taken page by page, so drawing never waits for a whole search. Nothing is kept for all pages.
- `ReaderPagedCache` keeps the text of at most 8 pages, loaded only for a long press or a page with matches.
- `ReaderPagedTextActions`: selection, handles and saving for paged books. The selected page may differ from the current page in continuous scroll.
- `PagedTextOverlay`: draws highlights, matches, selection and handles over the page picture inside the zoom layer.
- Storage: nullable `rects` column (`MIGRATION_4_5`), optional field in the backup format. The rectangles belong to the exact file (`fileHash`), so re-anchoring is not needed.
- "Read aloud from here" is hidden for PDFs, which have no read-aloud yet.

## Tests to add
- `PageTextTest`: cleaning, rectangles per line, right-to-left points.
- `PdfDocumentEngineTest`: search returns page and offset; locator round trip; Arabic folding.
- `PdfReaderTest`: long press, save, reopen, tap the highlight; matches on the page.
- Migration 4 to 5; backup export and import of rectangles.

## Do not touch
`core/contracts/`.

## Acceptance
- [auto] `.\scripts\verify.ps1` exits 0.
- [device] sample.pdf opens, page 3 renders, search finds a known word (UI tree shows the result count).
- [device] A highlight survives closing and reopening the book.
- [device] An Arabic PDF gives text in reading order.
- [human] Selection and search in 3 to 5 real PDFs.

## Known limits
- Scanned pages have no text, so nothing can be selected or found there.
- A match or selection cannot cross from one page to the next.

## Results (2026-12-23)
- [auto] PASS: `docs/evidence/T13b/verify-20261223-135524.txt` — 214 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 93 warnings.
- [device] PASS on `Small_Phone`, 2026-12-23, with generated PDFs (evidence: `reopened-after-force-stop-*`, `search-results-*`, `search-match-on-page-*` in `docs/evidence/T13b/`):
  - Page 3 renders; "desert" gives "1 / 2", then "2 / 2", with both matches coloured on the page.
  - Highlights are still there after force-stop, reopening and an update of the app.
  - Copied Arabic words with vowel marks have their letters in the right order (code points checked).
  - Handles dragged over two lines, the moved toolbar, a rotated page, continuous scroll, the Arabic interface.
  - On the final build: search in a PDF, and a 40-page PDF in continuous scroll. Fast flings are not stopped, the page number follows, and choosing the last short page keeps it current (`continuous-*.png`).
  - The other checks above were done on the build before the last review fixes.
  - Not checked on the device: selecting on a cropped page, a pinch across two pages, the search row in an EPUB.
- [human] open.
- Faults found on the device and fixed, each with a test:
  - "Search in book" was missing from the reader menu for PDFs.
  - Copied Arabic had vowel marks before their letter, "الله" came out as "هللا", some words had false spaces, and a long press took only part of a word.
  - The search panel and the bottom bar covered the match. After a jump the panel now shrinks to one row, and the page shrinks to fit below it. This applies to every format.
  - In continuous scroll, choosing a page that was already partly visible changed the number but did not move the page.
- Fault found on the device and fixed: the selection toolbar covered a word selected near the top of the page. In PDFs it now moves below the selection when there is room.
- Faults found in review and fixed, each with a test unless noted:
  - The end handle could stop inside a ligature (لا stored as one shape) and drop its last letter, or between a letter and its vowel mark.
  - Handles next to a vowel mark or a full stop in Arabic stood on the wrong side.
  - In continuous scroll, a finished search could move the page before a match was chosen. The test failed on the old code.
  - Tapping a highlight on the current PDF page offered a useless "Back" (no test).
  - A pinch across two pages in continuous scroll could select a word (suspected in review, guarded, no test).

- Second review, faults fixed:
  - Words in small print, such as footnotes, were joined when the page also had large text. Spaces are now judged by the height of the nearby letters (test).
  - In continuous scroll a fast fling could be stopped by the app's own page update (checked on the device, no test).
  - In continuous scroll, choosing a short last page was replaced by the page before it (test).

### Not fixed
- Arabic marks drawn by the file in a cell as large as the letter's own can still go to the neighbouring letter. Upside-down and sideways text is not reordered.
- In the Arabic interface, an English search result shows its "…" on the wrong side.
- Files opened from another app without lasting permission are not added to the library. This is by design (T15), but the empty library does not say so.
- The match colours in `PagedTextOverlay` are fixed values copied from `ReflowPageCanvas`, not `AppThemeTokens`. Change both together.
- In EPUB, TXT and other flowing books the toolbar stays at the top and may cover the selection there.
