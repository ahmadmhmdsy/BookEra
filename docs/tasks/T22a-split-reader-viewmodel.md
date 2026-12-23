# T22a — Split ReaderViewModel

- blueprint: docs/blueprint/tasks.md#t22a
- depends: T21
- size: L
- loop-safe: no

## Goal
`ui/screens/reader/ReaderViewModel.kt` is too large; split its responsibilities so later tasks (PDF, EPUB, TTS service) touch small files.

## Requirements
- Extract collaborators without behavior change: load (open/close/engines), navigation (pages, TOC, history), annotations (selection, highlights, bookmarks), search, speech bridge, settings bridge. ReaderViewModel keeps UI state and delegates.
- No public API change for ReaderScreen; all existing reader tests keep passing unchanged.
- Target ~800 lines per file; collaborators stay under `ui/screens/reader/`.

## Where things are now
| File | Holds |
|---|---|
| `ReaderViewModel` | Constructor, start-up order, bars, tap zones, pause and close; passes everything else on |
| `ReaderSession` | The shared state: UI state, open document, active book, current chapter |
| `ReaderDocumentLoader` | Opens and closes the book, loads chapters, lays out pages |
| `ReaderPagedCache` | Page pictures, thumbnails and page shapes for paged books |
| `ReaderNavigator` | Page turns, chapters, contents, links, footnotes, the way back |
| `ReaderAnnotationActions` | Selection, highlights, notes, bookmarks |
| `ReaderAnchors` | Finds where bookmarks, highlights and matches fall in the loaded chapter |
| `ReaderSearchActions` | Search in the book |
| `ReaderSpeechBridge` | Read-aloud |
| `ReaderSettingsBridge` | Reader settings |
| `ReaderProgressSaver` | Saving the position |
| `ReaderUiModels` | The UI state types |

## Results (2026-12-22)
- [auto] verify: PASS — `docs/evidence/T22a/verify-20261222-151741.txt` (172 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 94 warnings); no test file changed
- [auto] File size: PASS, the largest file is 650 lines
- [device] PASS (2026-12-23), together with T22b; see `docs/tasks/T22b-split-reader-screen.md`
