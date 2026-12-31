# T20b — Fastlane texts and screenshots check (2026-12-30, claude-code)

## Files

`fastlane/metadata/android/`:

| File | en-US | ar |
|---|---|---|
| `title.txt` | `BookEra: Offline EPUB Reader` (28 chars) | `بوك إيرا: قارئ كتب بلا إنترنت` (29 chars) |
| `short_description.txt` | 71 chars | 74 chars |
| `full_description.txt` | 1,782 chars | 1,630 chars |
| `changelogs/2.txt` (versionCode 2, 0.5.0) | present | present |
| `changelogs/3.txt` (prepared for 1.0 / versionCode 3) | present | present |
| `images/phoneScreenshots/` | 7 PNG (720x1280) | 6 PNG (720x1280) |

Limits checked: title ≤ 30, short description ≤ 80, full description ≤ 4000 characters — all pass in
both locales. No "ReadEra" keyword, no unverified claims, privacy wording matches About / READMEs
(no internet permission, no ads, no accounts, no analytics, on-device voices, books stay in their
folders), GPLv3 + repository URL only; no secrets, keys or signing material anywhere under
`fastlane/`.

Arabic name: `بوك إيرا` / `(BookEra)` matches the About screen and drawer (`بوك إيرا`, `حول بوك إيرا`);
the owner is still reviewing the Arabic name (T23d open item) — listed as `[human]`.

## Screenshots

Captured on the `Small_Phone` AVD (720x1280, 320 dpi, Android 16 / API 36, x86_64) from the QA
release build `app.bookera` 0.5.0 (vc 2) — `bookera-release-qa-20261227.apk` (SHA-256
`98024BE1…65DD`, debug-signed QA copy, not distributable). The dev-only Developer section is not
present (release build).

- `en-US`: `01-library.png`, `02-reader-highlights.png`, `03-quotes-and-notes.png`,
  `04-settings.png` (captured 2026-12-27 on the English install during the T20b session);
  `05-read-aloud.png` (Bilingual FB2, read-aloud sheet), `06-search-in-book.png` (BookEra EPUB 3
  Sample, Readium search `locators`, 1/1 result), `07-about.png` — captured 2026-12-30 on the fresh
  7-book library install.
- `ar`: `01-library.png` (RTL library with Bilingual FictionBook Sample, BookEra EPUB 3 Sample,
  عينة EPUB عربية and كليلة ودمنة), `02-reader.png`
  (كليلة ودمنة, Arabic Naskh reader), `03-read-aloud.png` (pg43007 TXT, Arabic read-aloud sheet,
  `AR 12 / 140`), `04-quotes-and-notes.png` (عينة EPUB عربية, quotes & notes sheet with 3
  highlights), `05-settings.png`, `06-about.png` — captured 2026-12-30 via
  `scripts/device.ps1 -Serial emulator-5554 -Locale ar -Launch` (per-app Arabic locale, RTL;
  Android reports config `[ar,en_US] ldrtl`), then restored to `en-US` with the same script.

Note (for the `[human]` approval): the library still shows QA fixture titles (e.g.
`Bilingual FictionBook Sample`, `BookEra EPUB 3 Sample`, `pg43007-arabic`) because the test library
is the fixture set; no real personal books were used. `01-library.png` (en-US) was captured before
this session's emulator reset and still shows `pg43007-arabic` as a file title, as the app does for
TXT files without embedded metadata.

## Result

- [auto] Fastlane files exist for en-US and ar with required limits/locales and screenshots; no
  secrets or signing material included — PASS.
- [human] Store texts, Arabic name and screenshots approval — still open for the owner.
