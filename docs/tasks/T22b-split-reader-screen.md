# T22b — Split ReaderScreen and viewer components

- blueprint: docs/blueprint/tasks.md#t22b
- depends: T22a, T27
- size: L
- loop-safe: no

## Goal
Split `ReaderScreen.kt`, `ReflowCanvasViewer.kt` and `ReaderAnnotationComponents.kt` so the reader UI files stay near 800 lines and later tasks touch small files.

## Requirements
- Split by responsibility without behavior change; keep existing test tags, callbacks and UI behavior intact.
- Target ~800 lines per file; extracted files stay under `ui/screens/reader/`.
- Do not change `core/contracts/` or the ReaderViewModel API beyond what T22a leaves.

## Where things are now
| File | Holds |
|---|---|
| `ReaderScreen` | The screen's state, the page area, and which sheet or panel is open |
| `ReaderTopBar` | Title, back, and the actions as buttons or one menu |
| `ReaderBottomBar` | Position and page controls |
| `ReaderSearchPanel` | Search in the book |
| `ReaderScreenCards` | Error and coming-soon cards, the web link question, the footnote sheet |
| `ReaderContentsSheet` | Contents, bookmarks and highlights |
| `ReaderAnnotationComponents` | Selection toolbar, note and highlight editing, bookmark ribbon |
| `ReflowCanvasViewer` | Text books, page by page |
| `ReflowContinuousScrollViewer` | Text books, scrolling |
| `ReflowPageCanvas` | Draws one page of text |

## Results (2026-12-22)
- [auto] verify: PASS — `docs/evidence/T22b/verify-20261222-152556.txt` (172 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 94 warnings)
- The first run failed one test (`verify-20261222-152029.txt`): `LibraryUiTest` changed two filters, waited for one card to show, and checked at once that the other was gone. It now waits for both. The test does not use the reader; it then passed four focused runs and the full run.
- [auto] File size: PASS, the largest file is `ReaderScreen.kt` with 709 lines
- Review: no defects. One small difference: the top bar's buttons use the state from the last time it was drawn, not the state at the moment of the tap. This matters only for two taps within about one frame.
- [device] PASS (2026-12-23), evidence in `docs/evidence/T22b/`: TXT and FB2 page, highlight, search and read aloud; CBZ pages and shows thumbnails (comics have no text to highlight, search or read aloud)
- Two older faults found on the device and fixed, each with a test that failed on the old code:
  - Search results next to a paragraph break showed an empty preview. The text is now put on one line.
  - An Arabic paragraph in a book marked English was given to the English voice, which skipped through it. It now goes to the Arabic voice, but only when most of its letters are Arabic; a paragraph that just quotes an Arabic word keeps the book's voice. The book's language still wins in other cases.
