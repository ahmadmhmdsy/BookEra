# T13c — Margin crop and two-page split

- blueprint: docs/blueprint/tasks.md#t13
- depends: T13b
- size: L
- loop-safe: no

Status 2026-12-26: code, automatic checks and the device check are done; the [human] check with a real scanned PDF is open.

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
- One crop for the whole book; odd and even pages can't have different margins. Covers share that crop:
  Auto crop does not sample covers, but the crop is drawn on them too. On the test scan a full-bleed
  cover lost the lower part of its title and the back cover lost its top band and footer (split still
  keeps both whole; Reset crop cuts nothing and smaller margins show the whole page).
- Auto crop works on small page pictures and ignores tiny isolated marks, so a small printed page number
  far below the text can be cut. The reader's own page number and progress still point to the file page.
- A spread is split exactly in the middle.
- Auto crop looks at its samples one after another with no busy indicator. Changing a margin or the split
  switch by hand stops it, so it cannot overwrite the hand-set view.
- A selection that crosses from one half of a spread to the other can keep only part of its highlight,
  because the two halves are shown in different windows.

## Results (2026-12-26)
- [auto] PASS: `docs/evidence/T13c/verify-20261223-163144.txt` — 232 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 93 warnings.
- [device] PASS (2026-12-26): `emulator-5554` (`Small_Phone`, Android 16, debug build) with a generated 5-page PDF — portrait full-page cover, three landscape two-page scans (book pages 1–6), portrait full-page back cover. The user allowed the emulator for this check.
  - Auto crop: produced Start 8 / Top 9 / End 9 / Bottom 26 %, the same on a second run. The body text and running header stay inside the crop; the bottom edge follows the body ink of the sampled pages (a tiny printed page number far below it is ignored). Reset crop went back to 0 % and showed the whole scan including the printed page number; dragging Top to 6 % moved the page and its label; Auto crop restored 8/9/9/26. Evidence: `uncropped-spread.png`, `auto-crop-settings.png`, `cropped-spread.png`, `reset-crop.png`, `manual-top-margin-settings.png`, `manual-top-margin-page.png`.
  - Split: the three spreads came out in reading order (cover → book page 1, 2 → 3, 4 → 5, 6 → back cover). The bottom bar kept the file page: "Page 2 of 5" at 25 % on both halves of the first spread, "Page 3 of 5" at 50 % on both halves of the second, "Page 4 of 5" at 75 % on both halves of the third. Previous from book page 3 went back to the right half of the first spread; Next from book page 3's left half went to book page 4's right half and then book page 5's left half. Next at the back cover stayed on page 5; Previous went to the last half (book page 6, "THE END"); Next returned to page 5. Covers stayed whole under split, and the all-pages grid showed whole file pages with the intact cover and spreads. Evidence: `split-half1.png`, `split-half2.png`, `split-half2-chrome.png`, `split-page3-left.png`, `split-page3-left-chrome.png`, `split-page4-right-chrome.png`, `split-page5-left-chrome.png`, `split-back-to-half2.png`, `split-cover.png`, `split-back-cover.png`, `all-pages.png`, `next-stays-on-last.png`, `previous-to-last-half.png`.
  - Continuous scroll: turning it on stacked both halves of the last spread in order (book page 5 above book page 6), scrolling reached both, and the bar showed "Page 4 of 5" at 75 %; turning it off returned to paged mode on the left half of page 4 (book page 5). Evidence: `continuous-scrolled.png`, `continuous-chrome.png`.
  - Reopening: after force-stop and relaunch the reader opened directly on the right half of page 2 with the crop and split intact; screenshots before and after are byte-identical (SHA-256 `3b7ef6c8…`), and the settings sheet showed 8/9/9/26 with split on and continuous off. Evidence: `reopen-before.png`, `reopen-after.png`, `reopen-after-chrome.png`, `reopen-settings.png`.
  - Logcat: no app error or warning lines and no `FATAL EXCEPTION` or `ANR in`; the only error-level lines are emulator system noise (Wi-Fi, missing android.xr flag package, Photos picker database). Evidence: `logcat-check.txt`.
  - Findings on the device, not changed in code: (1) the single whole-book crop is also drawn on the covers. On this full-bleed test cover Auto crop cut the lower part of the title, and on the back cover it cut the top band and footer; split still leaves both covers whole. (2) Auto crop ignored the tiny printed page number below the body text and cut it off, while the reader's own page number stayed right. Both are recorded under Known limits for the [human] check to judge on a real scan.
- [human] open: crop and split on a real scanned two-page PDF — including whether covers should be exempt from the crop and whether losing printed page numbers matters.
- Added: `domain/reader/PageView.kt` (margins, slots, split rule and halves in both directions), `domain/reader/MarginDetector.kt` (auto crop from up to 12 small page pictures), Room 5 → 6 table `page_views` keyed by `fileHash` (kept when a book leaves the library, included in backup), and the "Page view" section in reader settings for paged books.
- Rendering: one bitmap per page is shown through a window; crop and split draw the page larger. The half being read is saved in `Locator.progression` (0.0 or 0.5) so reopening returns to the same half. Search, highlights, contents, page numbers, thumbnails and progress still use the pages of the file.
- Tests added: `PageSlotsTest` (6), `MarginDetectorTest` (6), `PageViewReaderTest` (6: split turning and reopening, selection and highlight on a half, search match in both directions, settings/auto crop/reset/RTL, continuous scroll, selection and highlight on a cropped page), migration 5 → 6 and page view survival in `BookEraDaoTest`, backup round-trip in `BackupManagerTest`.
- Faults found in review and fixed:
  - A split page was centred in its window, so the left half showed the middle of the page. The whole page is now aligned to the start and shifted by hand so exactly the chosen region shows (the selection test picks "The" on the left half and "dog" on the right).
  - Automatic crop could finish after a margin or split change by hand and overwrite it; a hand change now stops it.
- Not checked on the device: highlights and search on cropped pages, and a selection that crosses the two halves. The [device] line above is now covered.
