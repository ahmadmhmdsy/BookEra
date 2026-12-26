# T14b — Readium highlights, notes, bookmarks and search

- blueprint: docs/blueprint/tasks.md#t14
- depends: T14a
- size: L
- loop-safe: no

Status 2026-12-26: pending (after T14a).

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
  and locators.
- `ReadiumSearchActions`: Readium `SearchService` results → `SearchResult`, match navigation.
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
- [auto] `.scriptserify.ps1 -Task T14b` passes.
- [device] A highlighted Readium book reopens with the highlight; search finds a word and jumps to it.
- [human] Highlights and fonts look right.

## Known limits
- Selection across resource boundaries is limited by Readium's navigator.
- Search results in fixed-layout pages follow Readium's service behaviour.

## Results
- (filled in on completion)
