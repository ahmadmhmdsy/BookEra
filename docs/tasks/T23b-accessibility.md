# T23b — Accessibility (release readiness)

- blueprint: docs/blueprint/tasks.md#t23
- depends: T13, T14, T17
- size: M (split of T23)
- loop-safe: no

Status 2026-12-27: implemented; automatic checks and [device] checks pass, including a 200%
font-scale spot check on the emulator. The [human] TalkBack walk-through is open. The parent T23
stays `doing` for T23c (Arabic QA) and T23d (privacy, icon, Arabic name, licences).

## Goal
Make the v1 reader and library usable with TalkBack and at 200% font scale, and meet WCAG AA text
contrast in all five reader colour modes and both shell themes.

## Requirements (T23b part of T23)
- Accessibility: content descriptions on all icon buttons, TalkBack order on library and reader
  chrome, 200% font scale without clipping, WCAG AA contrast for text in all 5 reader modes and
  both shell themes.
- (T23c Arabic QA, T23d privacy/icon/Arabic name/licence list and the other T23 requirements are
  separate splits; this file covers T23b only.)

## Design
- Contrast is data, not ad-hoc colours: `AppThemeTokens` gains `onTopBarContainerMuted` for
  secondary text on the top bar (Classic `#D9E9E7` = 5.28:1, Slate `#CCD1D7` = 10.39:1, and
  the dynamic theme composites `onPrimary` at 85% over `primary`). The hard-coded
  `onTopBarContainer.copy(alpha = …)` text usages move to that token.
- `AppThemeTokens` also gains `topBarAccent` (Classic `#FFD180` = 4.62:1, Slate `#E0B25A` =
  8.12:1, Dynamic `onPrimary`) for active states and progress drawn on the dark top bar. The
  active read-aloud icon previously used `primary`, which equals `topBarContainer` in the
  Classic theme (invisible); the library scan progress bars previously used `secondaryAccent`,
  which is tuned for light surfaces. Both now use `topBarAccent`.
- Reader colour modes: SEPIA and TWILIGHT muted text are darkened to reach 4.5:1 on their paper
  background (`#75604F` 5.04:1, `#9A948C` 4.72:1). Classic `secondaryAccent` is darkened to
  `#905500` (5.25:1 on surface, 4.59:1 on surfaceVariant, 5.68:1 on background) so the
  favourite heart and Material secondary role meet text contrast on both surfaces. The remaining
  accent/muted pairs in the five reader modes are asserted at 4.5:1 by `ThemeContrastTest`.
- The reflow page is a real accessibility node. Each page exposes its visible text (TextSlice line
  ranges + image alt text) as its content description, a click action for the reading controls, a
  long-click action that selects the word nearest the page centre, and, in paged mode, “Next page”
  and “Previous page” custom actions. This makes the TalkBack walk-through (open book → turn page →
  highlight) possible with the existing selection and highlight flows; the bottom-bar buttons keep
  their own descriptions. Continuous scroll exposes the same page text and long-click selection per
  page.
- TalkBack order is explicit where composition order differs from visual order: library top bar
  (traversalIndex 0) → filters/list (1) → FAB (2); reader top bar (0) → page (2) → selection
  toolbar (3) → bottom controls (mini player, back chip, bottom bar, 4) → brightness HUD (5).
  Compose builds the accessibility traversal list only from nodes that are traversal groups or
  screen-reader focusable; a non-focusable wrapper that only carries `traversalIndex` is ignored
  (confirmed against the Compose 1.7 bytecode). Every ordered container therefore sets
  `isTraversalGroup = true` next to its `traversalIndex`; the FAB is focusable itself and carries
  index 2 directly. Tests assert the indices through the unmerged semantics tree.
  Top-bars get a dynamic expanded height at large font scales (library title up to two lines,
  reader compact title up to three lines at ≥1.5× and the wide bar title + subtitle), and the
  compact reader title keeps its two-line layout at normal scale. The search hint uses a short
  variant at large fonts and the duplicates filter bar scrolls horizontally.
- The TTS mini player primary transport and auxiliary (tune/sleep/stop) controls stack in a column
  at ≥1.5× font scale so all controls stay on screen instead of being squeezed.

## Files likely touched
- `app/src/main/java/app/bookera/ui/theme/AppThemeTokens.kt`
- `app/src/main/java/app/bookera/ui/BookEraApp.kt`
- `app/src/main/java/app/bookera/ui/library/LibraryScreen.kt`
- `app/src/main/java/app/bookera/ui/screens/reader/ReaderTopBar.kt`
- `app/src/main/java/app/bookera/ui/screens/reader/ReadiumReaderScreen.kt`
- `app/src/main/java/app/bookera/ui/screens/reader/ReflowCanvasViewer.kt`
- `app/src/main/java/app/bookera/ui/screens/reader/ReflowContinuousScrollViewer.kt`
- `app/src/main/java/app/bookera/ui/screens/reader/ReflowPageAccessibility.kt` (new page text/description helper)
- `app/src/main/java/app/bookera/ui/screens/reader/ReaderScreen.kt`
- `app/src/main/java/app/bookera/ui/screens/reader/ReaderBottomBar.kt`
- `app/src/main/java/app/bookera/ui/screens/reader/ReaderSpeechControls.kt`
- `app/src/main/res/values/strings.xml`, `app/src/main/res/values-ar/strings.xml`
- tests: `ui/theme/ThemeContrastTest.kt` (new), `testsupport/ComposeSemantics.kt` (new),
  `ui/library/LibraryUiTest.kt`, `ui/reader/ReflowReaderViewModelAndUiTest.kt`,
  `data/speech/SpeechControllerAndReaderTtsTest.kt`

## Tests to add
- `ThemeContrastTest`: WCAG contrast (≥ 4.5:1) for reader text/muted/accent on background in all
  5 modes; shell text pairs on background/surface/surfaceVariant/top bar/drawer selection and the
  secondary accent on surface and background in both classic and slate; all format badge pairs.
- Library at 200% font scale: top-bar title (All books and Quotes & notes at two lines),
  compact search hint and input do not clip and stay inside the top bar; icon-only controls keep
  content descriptions. (Book-row labels were already ellipsis-safe; the layout tests cover the
  clipped chrome that failed at 200%.)
- Reader at 200% font scale: compact top bar title wraps to 2–3 lines unclipped inside the bar,
  subtitle stays hidden in compact, chapter title fits two lines; TTS mini player stacks auxiliary
  controls below transport and its speed chip text is unclipped.
- Page semantics: page content description includes visible page text and page number; custom
  actions turn pages; long-click selects a word and the highlight swatch saves a highlight
  (automated form of the TalkBack walk-through); continuous pages expose text/selection.
- Traversal order: library top bar before list (and FAB last in collections); reader top bar before
  page, selection toolbar after page, bottom bar last. The tests read the unmerged tree, locate the
  ordered traversal groups, and check that their clickables inherit the group index and node ids
  (selection toolbar index 3 included).
- Clickable-label audit: every clickable semantics node in library and reader has a text or
  content description (`LibraryUiTest` label test plus the reader chrome label test).
- 200% assertions use `lineCount`, `isLineEllipsized` and `didOverflowHeight`; `hasVisualOverflow`
  alone false-positives on text measured narrower than its max width (the search hint and the TTS
  speed label report `didOverflowWidth` while laid out correctly).

## Do not touch
- `core/contracts/`
- T14b/Readium reader logic and T17 Media3 service/player behaviour
- T23c Arabic QA, T23d privacy/icon/licences, T20/T24/T35/T36 scope
- stale untracked evidence and scratch files

## Acceptance
- [auto] Focused tests pass, then `.\scripts\verify.ps1` exits 0.
- [device] UI dump of library and reader: every clickable icon has a content description.
- [human] TalkBack walk-through of open book → turn page → highlight works.
- [auto] WCAG AA contrast is asserted by `ThemeContrastTest` for all reader modes and both shell
  themes; 200% font scale is covered by Robolectric layout tests (device font-scale check is
  desirable when the emulator is available).

## Notes for the agent
- Content-description static audit before changes: all icon-only buttons already carry a
  description in code; the device UI-dump check remains the source of truth for the merged tree.
- Emulator: the first half of the work had no device (`adb devices` empty); the user then made
  `emulator-5554` (Small_Phone) available. Do not start/stop AVDs. The emulator was shared: another
  app came to the foreground during early captures, so wrong-app captures were discarded and
  retaken after confirming BookEra in front; all kept dumps have `package=app.bookera`. Restore
  `font_scale 1.0` after any manual font-scale check (done; verified in the capture finally block).
- The reflow page long-click selects the nearest text to the page centre so TalkBack's
  double-tap-and-hold works without a pointer; then the highlight swatches in the selection
  toolbar save the annotation through the existing view-model path.
- Evidence folder: `docs/evidence/T23/`; T23b evidence uses the `t23b-` prefix.

## Results (2026-12-27)
- [auto] PASS: `docs/evidence/T23/t23b-verify-20261227-084310.txt` — contracts-check OK,
  assembleDebug OK, **307 tests, 0 failures, 0 errors, 1 allowlisted skip** (the pre-existing
  Windows settings test); lint **0 errors, 107 warnings** (same warning count as the T17 baseline).
  T17 baseline was 294 tests, so T23b adds 13 tests.
- Automated coverage: `ThemeContrastTest` (4; reader text/muted/accent in all five modes, Classic
  and Slate text pairs including the top bar and drawer selection, all format badge pairs);
  `LibraryUiTest` (11; 200% top-bar title/search hint, clickable-label audit, traversal order,
  existing 360dp/Arabic/collections tests); `ReflowReaderViewModelAndUiTest` (21; 200% compact
  top bar and chapter title, paged page text + Next/Previous custom actions, long-press selection
  and saved highlight, reader chrome labels and traversal including selection toolbar index 3,
  continuous-scroll page text/selection); `SpeechControllerAndReaderTtsTest` (14; 200% mini
  player stacking and unclipped speed label). No new skip was added.
- [device] PASS (2026-12-27): `emulator-5554` (`Small_Phone`, Android 16, 720x1280 @ 320 dpi),
  debug build installed with `device.ps1 -Install -Launch` over the existing install (app data
  kept), `font_scale 1.0`. Details in `t23b-device-notes.txt` and
  `t23b-device-ui-audit.txt`.
  - Library ("All books", 4 books): **12/12** clickable/long-clickable nodes expose a text or
    content-description label (self or child; Compose puts icon labels on children), 0 missing.
    Icon controls: Open navigation menu, Search library, More actions, Book actions ×4.
    Evidence: `t23b-library2-084512.png`, `t23b-library2-084513.xml`; repeat capture
    `t23b-library-084327.png`, `t23b-library-084328.xml`.
  - Reader (`english` TXT, chrome revealed with a centre tap): **6/6** clickable/long-clickable
    nodes labelled, 0 missing — page node ("Page 2 of 3." + all visible page text and paragraphs),
    Toggle page bookmark, Navigate back, Reader actions, Previous, Next. Evidence:
    `t23b-reader-chrome-0848.png`, `t23b-reader-chrome-0848.xml`; page-only
    `t23b-reader3-0847.png`, `t23b-reader3-0847.xml`.
  - 200% font-scale spot check (additional): with `font_scale 2.0`, library title, duplicates
    filter, rows, chips and progress render without clipped text (8/8 clickables labelled;
    `t23b-library-font200-085305.png`, `t23b-library-font200-085305.xml`); the reader shows "english", a two-line chapter title,
    7% and "Page 5 of 13 in chapter" without clipping (5/5 clickables labelled;
    `t23b-reader-chrome-font200-085417.png`, `t23b-reader-chrome-font200-085417.xml`). `font_scale` was restored to 1.0 and verified.
  - The emulator was shared: another app took the foreground during the first capture attempts.
    Wrong-app captures were discarded and evidence retaken after confirming BookEra in front; every
    kept dump has `package=app.bookera`.
- Test mechanics worth keeping: `SemanticsNode` wrappers are recreated on each tree walk, so
  identity checks compare `node.id`; traversal tests assert `isTraversalGroup` + inherited index
  on the unmerged tree; `hasVisualOverflow` false-positives on text measured narrower than its
  max width (the search hint and "1.00x" speed label did), so 200% tests assert line count plus
  ellipsis/height overflow instead.
- [human] open: TalkBack walk-through of open book → turn page → highlight on a device. The
  automated long-press selection + highlight test and the paged Next/Previous custom actions are
  the automated proxy; the parent T23 stays `doing` until the user confirms the walk-through and
  completes T23c/T23d.
- Seen (cosmetic, not blocking): at 200% the format placeholder on the 58 dp cover tile wraps
  "EPUB" onto two lines ("EP"/"UB"); it is fully visible, not clipped. The faint ghosting of the
  next page behind the translucent reader bottom bar is pre-existing (already visible in T11's
  `read-aloud-en-075842.png`, 2026-12-21) and was not changed here.

