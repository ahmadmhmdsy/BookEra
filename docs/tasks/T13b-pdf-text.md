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
- [auto] PASS: `docs/evidence/T13b/verify-20261223-124254.txt` — 207 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 93 warnings.
- [device] Partly done on `Small_Phone`, with a build from before the review fixes: the update keeps existing data (database 4 to 5), a generated Arabic PDF opens, a long press selects exactly the word touched, and the highlight is still there after force-stop and reopening. To repeat on the final build, with evidence.
- [device] Open: page 3, search with its result count, reading order of copied Arabic text, dragging the handles, the moved toolbar, continuous scroll, a rotated page.
- [human] open.
- Fault found on the device and fixed: the selection toolbar covered a word selected near the top of the page. In PDFs it now moves below the selection when there is room.
- Faults found in review and fixed, each with a test unless noted:
  - The end handle could stop inside a ligature (لا stored as one shape) and drop its last letter, or between a letter and its vowel mark.
  - Handles next to a vowel mark or a full stop in Arabic stood on the wrong side.
  - In continuous scroll, a finished search could move the page before a match was chosen. The test failed on the old code.
  - Tapping a highlight on the current PDF page offered a useless "Back" (no test).
  - A pinch across two pages in continuous scroll could select a word (suspected in review, guarded, no test).

### Not fixed
- The match colours in `PagedTextOverlay` are fixed values copied from `ReflowPageCanvas`, not `AppThemeTokens`. Change both together.
- In EPUB, TXT and other flowing books the toolbar stays at the top and may cover the selection there.
