# Architecture — BookEra

Standing rules for every task and agent (AI Studio Prompt 0, dsh AGENTS.md).

```text
You are building BookEra, an offline Android ebook and document reader (Kotlin, Jetpack Compose, Material 3). It is an original app inspired by ReadEra. Never use the names, icons, text or artwork of ReadEra.

PRODUCT
- Free, no ads, no accounts, no analytics, no network access in v1.
- Open source under GPLv3. Put the GPLv3 notice in an About screen.
- Languages: Arabic and English from the first build. All user-facing text in strings.xml (values/ and values-ar/). Full RTL support: use start/end, never left/right; mirror icons that imply direction.
- minSdk 26. Package: app.bookera.
- Books are never copied into the app. Only covers and thumbnails are cached.

ARCHITECTURE RULES (keep for the whole project)
- Single activity (MainActivity) with Navigation Compose. The reader is a navigation route, not a separate activity.
- Layers: ui/ (screens + ViewModels), domain/ (use cases, models), data/ (Room, DataStore, file access), engines/ (one package per format family), core/contracts/ (fixed interfaces below).
- Kotlin coroutines + Flow. Heavy work on Dispatchers.IO or Default, never on the main thread.
- Manual dependency injection through a single AppContainer class (no Hilt).
- Room for data, DataStore for settings, Paging 3 for long lists, Coil for images.
- Every engine is reached only through DocumentEngine. UI code never imports a format parser directly.
- Readium reader exception (T14a, 2026-12-26): complex or fixed-layout EPUBs open through Readium's `EpubNavigatorFragment`, which renders with its own WebView and therefore does not pass through `DocumentEngine` or the page-bitmap pipeline. `core/contracts/` is unchanged. Readium code is confined to `engines/readium/` and the Readium reader route/screens (`ReaderRouteViewModel`, `ReadiumReaderViewModel`, `ReadiumReaderScreen`, `ReadiumNavigatorHost`, and the pure route/preferences/locator mappers). A book with saved progress or annotations never switches readers; the route is persisted per `fileHash` and kept in backups. T14b extends the exception to highlights, notes, bookmarks and search: the stored form stays BookEra `BookAnnotation` rows keyed by `fileHash` + BookEra locator, Readium decorations/search are mapped in `engines/readium/` and the Readium reader screens, and the shared annotation repository, contents sheet and search panel are reused. The own reader is unchanged.
- Do not change any file under core/contracts/ unless I explicitly ask. If you think a change is needed, tell me instead of doing it.

DESIGN
- Shell theme through an AppThemeTokens class provided with CompositionLocalProvider. No hard-coded colors in screens.
- Default shell preset "Classic Teal & Warm Paper": top bar #00695C, background #FAF8F3. Also "Slate Dark" and "System Dynamic".
- Reader color modes (separate from the shell theme): Day, Night, Sepia, Twilight, Console.
- Bundled fonts (res/font): Literata, Source Serif 4, Plus Jakarta Sans, JetBrains Mono, OpenDyslexic, Noto Naskh Arabic, IBM Plex Sans Arabic. Arabic text must fall back to an Arabic font, never to a Latin-only one.
```
