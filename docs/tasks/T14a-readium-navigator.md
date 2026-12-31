# T14a — Readium navigator, routing, RTL, progress, fonts

- blueprint: docs/blueprint/tasks.md#t14
- depends: T06, T10, T22a, T22b
- size: L
- loop-safe: no

Status 2026-12-26: done (split out of T14 by the release plan); code, automatic checks and device checks pass, results below. The parent T14 [human] highlight/font check is tracked with T14b.

## Goal
Books that BookEra's own EPUB reader cannot show correctly — fixed-layout books and books with
tables, SVG, MathML, scripts, audio/video or complex CSS — open in Readium. Simple EPUBs stay in
BookEra's own reader. Once a book has a reader, it keeps it. Readium books get the reader top and
bottom bars, contents, reader settings (font, size, weight, spacing, theme, margins, alignment,
hyphenation, page-turn direction, scroll, brightness, orientation, volume keys), imported fonts,
RTL page turning, TOC navigation and saved progress; reopening returns to the saved page.

## Requirements
- A persisted per-book route (Room table `reader_routes`, keyed by `fileHash`, kept when the book
  leaves the library, included in backups). A book with saved progress or highlights never switches
  reader unless a route was already saved for it (so Readium positions carry over).
- Route rule: non-EPUB → own reader; saved route wins; saved progress/annotations without a route →
  lock to own reader; otherwise probe the EPUB on IO and choose Readium for fixed-layout, table, SVG,
  MathML, scripted/interactive, audio/video or complex-CSS books, own reader for simple books. A
  failed probe falls back to the own reader without locking the route.
- Readium publication opened off the main thread and closed when the reader leaves. The navigator
  fragment is hosted in Compose, with RTL-aware tap zones (start/end sides), volume keys, swipe/page
  buttons and bar toggling.
- `Locator` conversion both ways (Readium locator ↔ BookEra locator), including fragments and the
  ~32-character text context. TOC entries convert to `TocEntry` with levels.
- Reader settings map to `EpubPreferences`; reader colors come from `ReaderColorMode.toTokens()`.
  Bundled fonts and imported fonts are declared through `@font-face` and served from the
  publication container; selecting a font, theme, size, weight, spacing, margins, alignment,
  hyphenation, direction or scroll updates the open navigator.
- `MainActivity` installs Readium's dummy fragment factory before `super.onCreate` so rotation and
  process death restore read without crashing.

## Design
- `domain/reader/ReaderRoute.kt`: route enum, probe outcome, pure `ReaderRoutePolicy.decide`.
- `engines/readium/EpubComplexityProbe.kt`: reads the OPF, manifest, spine items and CSS from the zip
  with a bounded budget and reports simple / complex (with a reason) / failed.
- `data/local/entity/ReaderRouteEntity.kt`, `ReaderRouteDao`, `ReaderRouteRepository`; Room 6 → 7.
- `ui/screens/reader/ReaderRouteViewModel.kt` decides the route and persists it once; the reader route
  in `BookEraApp` then shows the existing `ReaderScreen` or `ReadiumReaderScreen`.
- `engines/readium/ReadiumPublicationLoader.kt`: opens a Readium `Publication` through
  `AssetRetriever` + `PublicationOpener`; adds font links to the manifest and wraps the container in a
  `CompositeContainer` serving font bytes.
- `engines/readium/ReadiumFonts.kt`, `ReadiumPreferencesMapper.kt`, `ReadiumLocatorMapper.kt`:
  pure mapping helpers.
- `ui/screens/reader/ReadiumReaderViewModel.kt`, `ReadiumReaderScreen.kt`,
  `ReadiumNavigatorHost.kt`: state, progress saving, settings, fragments and chrome.
- Architecture exception: unlike the own engines, Readium's navigator is a Fragment/WebView and
  renders itself, not through the page-bitmap path. `DocumentEngine` and the other contracts stay
  unchanged; Readium is reached only from the reader route and kept inside `engines/readium` and the
  Readium reader screens. This is recorded in `docs/blueprint/architecture.md`.

## Tests added
- `ReaderRoutePolicyTest`: every branch of the rule, including saved state preventing a switch and
  saved routes winning.
- `BookEraDaoTest` (existing v1 → v7 migration test now includes `MIGRATION_6_7`) and
  `ReaderRouteBackupTest`: archive contains `readerRoutes`; import merges by newest `updatedAt`
  and skips unknown engines.
- `EpubComplexityProbeTest`: simple, table (including the new `sample.epub` table and
  `arabic.epub`), SVG, MathML, script, media, iframe, fixed layout, CSS flex/absolute, missing
  container fallback and corrupt archives.
- `ReadiumPublicationLoaderTest`: opens the real generated sample and Arabic EPUBs through
  `ReadiumPublicationLoader`, checks metadata, TOC entries and nested TOC levels, fragments, the
  ~32-character text context and locator round trips.
- `ReadiumPreferencesMapperTest`: theme, font, size, weight, spacing, margins, alignment,
  hyphenation, page-turn direction, scroll, fixed-layout handling and RTL/Arabic rules.
- `DebugToolsTest` / `EngineMetadataTest` updated for the new `arabic.epub` fixture (10 generated
  files); the existing own-reader tests still pass with the table in `sample.epub`.
- `BookEraAppOpenWithTest` still passes for corrupt EPUBs / open-with.

## Do not touch
- `core/contracts/`
- the own EPUB reader's parsing/pagination behaviour

## Acceptance
- [auto] `.scriptserify.ps1 -Task T14a` passes.
- [device] `sample.epub` opens through Readium; TOC navigation works; reopening restores the page.
- [device] An Arabic EPUB turns pages right-to-left.

## Known limits
- Readium renders through its own WebView; page images, hashing/pagination and decorations do not go
  through `DocumentEngine`. T14b adds highlights and search.
- Vertical page margin has no Readium equivalent; only the horizontal margin maps to
  `pageMargins`. Fixed-layout books ignore continuous scroll and font/size preferences where the
  publisher's layout fixes them.
- Remote resources cannot load because BookEra has no internet permission.
- Imported fonts added or removed while a Readium book is open reopen the publication at the current
  position; this is a visible reload.

## Results (2026-12-26)
- [auto] PASS: `docs/evidence/T14a/verify-20261226-111839.txt` — 256 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 95 warnings.
- [device] PASS (2026-12-26): `emulator-5554` (`Small_Phone`, Android 16, debug build), final T14a build, with the generated 10-file library. The user allowed the emulator for device checks.
- Routing: the generated `sample.epub` (chapter 3 contains a table) probes as `Complex("table")` and opens in Readium (`BookEra EPUB 3 Sample`), with the cover, custom reader bars and the TOC button; a simpler EPUB probes as `Simple` and stays in the own reader, covered by `EpubComplexityProbeTest` and `ReaderRoutePolicyTest`.
- Reading and TOC: Readium rendered the cover and chapters; the contents sheet listed the 3 sample entries and selecting Chapter 2 jumped to it at 50 %; Next advanced to the Chapter 3 table at 67 %. The top bar was hidden by the centre tap and the left tap zone went to the previous page in the LTR book. Evidence: `open-epub.png`, `toc.png`, `chapter2.png`, `chapter3.png`, `chrome-hidden.png`, `tap-left-previous.png`.
- Reopening: after closing and relaunching, the same book reopened directly in Readium at Chapter 2, 50 %, with the saved position and route intact. Evidence: `relaunch.png`.
- Settings: the reader settings sheet opened from the top bar; Night theme applied to the Readium page and persisted on reopen. Evidence: `settings.png`, `night-theme.png`.
- Arabic RTL: the generated `arabic.epub` (`dc:language=ar`, `page-progression-direction=rtl`) opened in Readium in RTL; the bottom Previous/Next arrows were mirrored and the labels stayed semantic. Tapping the start (left) side moved forward from 0 % to 33 %, the library card saved 33 %, and reopening restored 33 %. The Arabic contents sheet showed both chapters and opened the Arabic table in Chapter 2 with the columns in RTL order. Evidence: `arabic-epub-open.png`, `arabic-rtl-next.png`, `arabic-library.png`, `arabic-reopen.png`, `arabic-toc.png`, `arabic-chapter2.png`.
- Final fixture check (after adding a nested TOC entry to `arabic.epub`): the installed final APK was reseeded (10 files), the new 4.2 kB Arabic EPUB opened in Readium at 0 %, the contents sheet showed the two chapters plus the indented `ملاحظات ختامية` entry, and tapping it jumped to the notes section at 67 % with the heading under the top bar. Evidence: `final-library-seeded-112325.png`, `final-arabic-open-112344.png`, `final-arabic-toc-nested-112402.png`, `final-arabic-notes-jump-112425.png` (UI dumps alongside).
- Known device observations: the vertical page margin has no Readium equivalent, so page 2's first line sits close under the top bar; hiding the bars briefly repaginates the WebView; imported-font changes reopen the publication; the custom bars and the cover/Chapter 3 layout were checked on the phone-sized emulator only.
