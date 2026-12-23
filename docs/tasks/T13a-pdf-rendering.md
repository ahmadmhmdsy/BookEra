# T13a — PDF rendering with PDFium

- blueprint: docs/blueprint/tasks.md#t13
- depends: T22a, T22b
- size: M
- loop-safe: no

Status 2026-12-23: code, automatic checks and device checks done; the [human] check with real PDFs is open.

## Goal
Show PDF pages through PDFium instead of Android's `PdfRenderer`, with contents, passwords and a page grid. Text selection and search are T13b; crop and two-page split are T13c.

## Requirements
- Page rendering on a background dispatcher, pinch zoom, double-tap zoom, thumbnail grid.
- Keep at most 3 rendered pages in memory; close PdfDocument on exit.
- Handle password-protected and very tall pages.

Pinch zoom, double-tap zoom, the thumbnail strip and the 3-page limit already exist (`PagedImageViewer`, `ReaderPagedCache`).

## Design
- `engines/pdf/PdfFile.kt`: small internal interface (page count, outline, page size, draw page, close) and an opener taking a file descriptor and password. The real one uses `PdfiumCore(...).newDocument(pfd, password)`; tests use a fake. Create `PdfiumCore` only when a PDF opens, off the main thread.
- `PdfDocumentEngine` gets the opener as a constructor parameter. Unreadable file: `BookCorruptedException`. A native library load error must not be reported as a corrupted file.
- Contents come from the PDF outline (nested levels); without one, keep the page-number list. Ignore entries outside the page range.
- Password: `DocumentEngine.open` is a frozen contract, so add a separate interface in `domain/reader` with `open(source, password)`, and a `BookPasswordException` in `engines/common`. The loader maps it to two new `ReaderErrorKind`s (needed, wrong) and a password card asks for it. Never save the password.
- Page grid: a sheet opened from the bottom bar of paged books, following the page direction. Ask for a thumbnail only after a cell stays visible briefly, so a fast scroll does not queue every page. Raise the thumbnail cache from 16 to about 96, and ask again when a visible thumbnail was evicted.
- New strings in English and Arabic.

## Bugs found in the current code (seen in code, not reproduced)
- Tall pages are stretched: `renderPage` limits the height to 2400 px without reducing the width. Limit total pixels instead and keep the page's shape. Continuous scroll also limits the shape to 0.25 (`PagedImageViewer.kt:304`).
- `ReaderPagedCache.requestPagedThumbnailIfNeeded` does not catch a failed render, so one unreadable page can crash the reader.

## Tests to add
- Engine with a fake PDF: outline, page-number fallback, password needed and wrong, tall page keeps its shape, closes once, page `Locator` round trip.
- Reader: password card (wrong, then right), page grid opens the chosen page, a failed thumbnail does not crash.
- `ReaderErrorHandlingTest` opens `broken.pdf` with the real engine: give it a fake opener that fails.

## Do not touch
- core/contracts/

## Acceptance
- [auto] `.\scripts\verify.ps1` exits 0
- [device] sample.pdf opens and page 3 renders; the grid opens a page; a password-protected PDF opens
- [human] Real PDFs look right: Arabic, scanned, password-protected

## Known limit
Zooming enlarges the rendered page and does not redraw it sharper.

## Results (2026-12-23)
- [auto] PASS: `docs/evidence/T13a/verify-20261223-080818.txt` — 181 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 93 warnings.
- [device] PASS on `Small_Phone` (2026-12-23), with generated PDFs and `sample.pdf`: page 3 renders, the grid opens a page (English and Arabic), a wrong password is refused and the right one opens the file, and tall pages scroll. Evidence: PNG files in `docs/evidence/T13a/`.
- Fault found on the device and fixed: with the keyboard open, Android moved the whole window up and the app added its own space for the keyboard on top, so the password card was cut off. `MainActivity` now uses `adjustResize`, and the card stays below the top bar. On a small phone the card scrolls to reach its buttons (`docs/evidence/T13a/password-keyboard.png`). The reader's search panel was checked with the keyboard open too.
- Fault found in review and fixed: a page still being drawn while the device was turned was kept at the old size. The test failed on the old code.
- After all device and review fixes, verify again: PASS, `docs/evidence/T13a/verify-20261223-092018.txt` — 195 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 93 warnings.
- [human] open.
- Review: a PDFium load failure was reported as a damaged file, a cancelled open left the file open, a failed page count left the file open, and the page grid could reopen after an error. All four are fixed; the first two have tests.

### Not fixed
- A page that cannot be drawn still replaces the whole book with the damaged-file card when it is opened (comics too). This is older than T13a, but the page grid makes it easier to reach. Its thumbnail is safe.
- A damaged PDF whose outline loops back on itself might hang inside PDFium (not reproduced).
- Bookmarks and the page title now use the last contents entry at or before the page, when the PDF has an outline.
