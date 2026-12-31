# T14b — Readium highlights, notes, bookmarks and search

- blueprint: docs/blueprint/tasks.md#t14
- depends: T14a
- size: L
- loop-safe: no

Status 2026-12-26: code, automatic checks and device checks done; the [human] highlights and fonts check is open.

## Goal
Highlights, notes, bookmarks and in-book search work in Readium books and use the same stored
annotations (keyed by `fileHash` + BookEra locator) and the same contents sheet as the own reader, so
state survives backups and reader routes never change.

## Requirements
- Selection in the Readium navigator offers highlight colors and note actions matching the own
  reader; highlights are drawn with Readium's Decoration API and restored on reopen.
- Saved highlights are stored as `BookAnnotation` with a locator carrying Readium text context and
  fragments; a paired end locator marks the range.
- Tapping a quote in the contents sheet jumps to its Readium position. Highlights whose text can no
  longer be found are marked orphaned rather than deleted.
- Bookmarks toggle the current Readium position and appear in the contents sheet.
- Search uses Readium's search service, handling Arabic normalization the same way as the own reader,
  with the same search UI / previous-next match behaviour.
- Existing annotations from an own-reader book are never reinterpreted for Readium without route
  carry-over; route persistence from T14a protects this.

## Design
- `ReadiumDecorationMapper` / `ReadiumAnnotationMapper`: BookEra annotations ↔ Readium `Decoration`
  and locators; paired start/end locators, bookmark creation/lookup and quote probes.
- `ReadiumSearchActions`: Readium `SearchService` results → the shared `List<Locator>` search state and
  match navigation, so the existing `SearchBarPanel` and previous/next behaviour are reused instead
  of adding a bespoke `SearchResult` type.
- `BookEraSearchAlgorithm`: registered as Readium's `SearchService` algorithm by
  `ReadiumPublicationLoader`, so Readium search uses the same `ReaderTextUtils` matching and Arabic
  normalization as the own reader.
- Extend `ReadiumReaderViewModel` and `ReadiumReaderScreen` with selection actions, decorations,
  bookmarks, quotes tab and search panel, reusing the existing sheets/strings where possible.

## Tests to add
- Mapper round trip for highlight/underline/note decorations and locators.
- Search result mapping and Arabic query normalization.
- Annotation persistence/reopen on Readium path; orphan marking.
- Bookmark toggle and contents integration.

## Do not touch
- `core/contracts/`
- T14a's routing rule

## Acceptance
- [auto] `.scripts\verify.ps1 -Task T14b` passes.
- [device] A highlighted Readium book reopens with the highlight; search finds a word and jumps to it.
- [human] Highlights and fonts look right.

## Known limits
- Selection across resource boundaries is limited by Readium's navigator. Readium returns one
  selection locator; the paired end locator is derived from its context and selected text, and the
  decoration and quote jump anchor on the start locator's text context (TextQuoteAnchor).
- Orphan checking runs after open, off the main thread and debounced, using a Readium text search
  plus quote probe. Only a definite miss marks an annotation orphaned; search failures leave the
  stored flag unchanged. Bookmarks are not orphan-checked. Orphan detection is covered by
  `ReadiumReaderViewModelTest`, not by changing a book on the emulator.
- The search panel reuses `SearchBarPanel`; "Match typed tashkeel" maps to
  `SearchService.Options.diacriticSensitive` and to `BookEraSearchAlgorithm`'s mark-exact mode, and
  results are capped at 100. Results in fixed-layout pages follow Readium's service behaviour.
- Readium 3.4.0 ignores `PublicationOpener`'s constructor-level `onCreatePublication`; the loader
  passes it to `open()` instead. That is what installs `BookEraSearchAlgorithm` and the font links;
  keep it there on future Readium updates.

## Results (2026-12-26)
- [auto] PASS: `docs/evidence/T14b/verify-20261226-124202.txt` — contracts-check OK, assembleDebug OK,
  283 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 95 warnings (T14a baseline: 256 tests, 0
  failures, 1 skip, 95 warnings; 27 new tests).
- [device] PASS (2026-12-26): `emulator-5554` (`Small_Phone`, Android 16, debug build), final T14b
  build, generated test library installed. The user allowed the emulator for device checks.
- Selection and highlights: long-press/drag selected "progress" in Chapter 3 and the custom selection
  toolbar offered the highlight colors and Note action (native ActionMode hidden). Yellow was applied,
  then the highlight was reopened and edited to Blue with the note "Progress saved note"; the quote
  tab listed the note and the decoration showed the note underline. Selecting "stored" and choosing
  Note saved a yellow highlight with the note "Selected note" (the quote stayed captured while the
  note dialog was open). Evidence: `t14b-selection-124500.png`, `t14b-highlight-yellow-124516.png`,
  `t14b-edit-sheet-124532.png`, `t14b-edit-sheet-expanded-124557.png`,
  `t14b-note-saved-124625.png`, `t14b-selection2-124954.png`, `t14b-note-dialog-125006.png`,
  `t14b-note-selection-saved-125030.png`, `t14b-quotes-two-125035.png`.
- Reopen and contents: after closing/force-stopping and relaunching, the book opened at Chapter 3
  (75 %) with the blue highlight, underline and position intact; the contents sheet's Quotes & notes
  tab listed both entries. From Chapter 2, tapping the first quote jumped back to the highlighted
  Chapter 3 passage. Evidence: `t14b-relaunch-124830.png`, `t14b-highlight-reopen-124858.png`,
  `t14b-quotes-tab-124711.png`, `t14b-away-page-124731.png`, `t14b-quotes-from-ch2-124743.xml`,
  `t14b-quote-jump-124756.png`.
- Bookmarks: Add bookmark in the contents sheet saved the current position (75 %, Chapter 3); the
  Bookmarks tab listed it and reopened with the book after a force-stop. Jumping to it from
  Chapter 2 returned to 75 %, where the button changed to Remove bookmark. Evidence:
  `t14b-bookmark-added-124653.png`, `t14b-bookmark-reopen-124915.png`,
  `t14b-bookmark-from-ch2-124930.xml`, `t14b-bookmark-jump-124936.png`.
- English search: opening the search panel, typing "table" and submitting found 1/1 match in
  Chapter 3; tapping it jumped to the table with the match underlined, and the panel collapsed to
  the counter/previous/next row. Evidence: `t14b-search-open-124400.png`,
  `t14b-search-results-124412.png`, `t14b-search-jump-124423.png`.
- Arabic search: selecting "والملاحظات" and choosing Search in book opened Readium search with the
  normalized query and found 1/5 matches across vowelled and unvowelled text; the tashkeel toggle
  showed the "Type tashkeel to narrow" hint with an unvowelled query and kept the same matches. The
  highlighted Arabic word renders right-to-left and survived selecting Source Serif 4 (then
  restored Literata and Night). Evidence: `t14b-arabic-selection-125210.png`,
  `t14b-arabic-search-125233.png`, `t14b-arabic-search-strict-125302.png`,
  `t14b-arabic-highlight-125419.png`, `t14b-font-source-serif-125533.png`,
  `t14b-font-page-125631.png`, `t14b-font-restored-125712.png`, `t14b-night-restored-125810.png`.
- Automated coverage: `BookEraSearchAlgorithmTest` (5; defaults, Arabic folding, typed tashkeel,
  offsets, case), `ReadiumAnnotationMapperTest` (8; selection draft/end anchor, note creation,
  bookmark snippet/lookup, quote probe and confirmation), `ReadiumDecorationMapperTest` (5;
  highlight/underline decorations, tint, search decorations, id parsing, skipped annotations),
  `ReadiumSearchActionsTest` (6; Arabic normalization, tashkeel toggle, jump/next/previous wrapping,
  selection search, empty query, quote presence), `ReadiumReaderViewModelTest` (3; orphan marking
  and restore, edit/reopen/delete, bookmark toggle and contents state). `ReadiumPublicationLoaderTest`
  now opens a real generated book through the fixed loader and checks the strict vowelled query.
- Device test state: the generated fixtures keep the test annotations — `sample.epub` has the Blue
  "progress" note, the Yellow "stored" note and one Chapter 3 bookmark; `arabic.epub` has one Yellow
  highlight on "والملاحظات". The test library remains installed on the emulator; no app data was
  cleared.
- [human] open: highlights and fonts look right on a real phone. The parent T14 stays `doing` until
  this check; all code, automatic and device items for T14a and T14b are done.
