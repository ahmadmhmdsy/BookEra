# T13c — Margin crop and two-page split

- blueprint: docs/blueprint/tasks.md#t13
- depends: T13b
- size: L
- loop-safe: no

Status 2026-12-23: code and automatic checks done; the device check is blocked (no emulator or phone connected) and the [human] check with a real scanned PDF is open.

## Goal
Scanned books are readable on a phone: empty margins can be cut away, and a scan of two facing
pages can be read one page at a time. The choice is remembered for each book.

## Requirements
- Reader settings of paged books (PDF, CBZ/CBR) get a "Page view" section: an automatic crop button,
  four sliders (left, top, right, bottom), a reset button and a "Split two-page scans" switch.
- The choice belongs to the book (`fileHash`), survives removing the book from the library, and is
  part of the backup.
- Page numbers, contents, thumbnails, highlights, search and progress keep meaning the pages of the file.
- Search, highlights and text selection work on cropped and split pages.
- At most 3 rendered pages stay in memory.

## Design
- `domain/reader/PageView.kt`: margins, the split switch and `PageSlots`, which turns pages of the file
  into the places shown one after another ("slots"). A split page has two slots, any other page one.
- Only pages wider than tall are split; covers and single pages stay whole. The first half is the right
  one when the book turns right to left. Crop cuts the outer edges, never the middle of a spread.
- `domain/reader/MarginDetector.kt` finds the empty margins on small pictures of up to 12 pages and takes
  the smallest of each side, so that no sampled page loses content.
- The picture of a page is drawn whole and shown through a window, so both halves share one bitmap and
  the text layer keeps using fractions of the page. A cropped page is rendered larger to stay sharp.
- Room 5 → 6: table `page_views`, keyed by `fileHash`.
- The half being read is kept in `Locator.progression` (0.0 or 0.5) when the locator has no `charOffset`.

## Tests to add
- `PageSlotsTest`, `MarginDetectorTest`: geometry, order in both directions, blank and full pages.
- Migration 5 → 6, and the backup of page views.
- `PageViewReaderTest`: split navigation, reopening on the second half, cropping, settings controls.

## Do not touch
- `core/contracts/`

## Acceptance
- [auto] `.\scripts\verify.ps1 -Task T13c` passes.
- [device] A PDF with a portrait cover and two-page scans: automatic crop, split, page turning both ways,
  continuous scroll, reopening.
- [human] Crop and split look right on a real scanned two-page PDF.

## Known limits
- One crop for the whole book; odd and even pages can't have different margins.
- A spread is split exactly in the middle.
- Auto crop looks at its samples one after another with no busy indicator. Changing a margin or the split switch by hand stops it, so it cannot overwrite the hand-set view.
- A selection that crosses from one half of a spread to the other can keep only part of its highlight, because the two halves are shown in different windows.

## Results (2026-12-23)
- [auto] PASS: `docs/evidence/T13c/verify-20261223-163144.txt` — 232 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 93 warnings.
- [device] BLOCKED: no emulator or phone was connected (`adb devices` empty, checked 2026-12-23 and again 2026-12-26), and the instructions forbid starting an emulator. Still to run with `.\scripts\device.ps1 -Task T13c`: a PDF with a portrait cover and two-page scans — automatic crop, split, page turning both ways, continuous scroll and reopening.
- [human] open: crop and split on a real scanned two-page PDF.
- Added: `domain/reader/PageView.kt` (margins, slots, split rule and halves in both directions), `domain/reader/MarginDetector.kt` (auto crop from up to 12 small page pictures), Room 5 → 6 table `page_views` keyed by `fileHash` (kept when a book leaves the library, included in backup), and the "Page view" section in reader settings for paged books.
- Rendering: one bitmap per page is shown through a window; crop and split draw the page larger. The half being read is saved in `Locator.progression` (0.0 or 0.5) so reopening returns to the same half. Search, highlights, contents, page numbers, thumbnails and progress still use the pages of the file.
- Tests added: `PageSlotsTest` (6), `MarginDetectorTest` (6), `PageViewReaderTest` (6: split turning and reopening, selection and highlight on a half, search match in both directions, settings/auto crop/reset/RTL, continuous scroll, selection and highlight on a cropped page), migration 5 → 6 and page view survival in `BookEraDaoTest`, backup round-trip in `BackupManagerTest`.
- Faults found in review and fixed:
  - A split page was centred in its window, so the left half showed the middle of the page. The whole page is now aligned to the start and shifted by hand so exactly the chosen region shows (the selection test picks "The" on the left half and "dog" on the right).
  - Automatic crop could finish after a margin or split change by hand and overwrite it; a hand change now stops it.
- Not checked on the device: everything in the [device] line above; also highlights and search on cropped pages, and a selection that crosses the two halves.
