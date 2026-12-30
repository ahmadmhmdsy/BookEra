# T20b upgrade check — QA release over previous install (2026-12-27)

Status: **data-preservation and benchmark-build checks passed; T20b itself is still in progress**
(10k benchmark, 16 KB image gap and Arabic screenshots are pending). See
../handoffs/2026-12-27-t20b-resume.md for the full resume state.

## Artifacts

- Release rebuild from the T20b tree (HEAD b48add0 + uncommitted T20b benchmark build type):
  `app/build/outputs/apk/release/app-release-unsigned.apk`, 23,640,474 bytes,
  sha256 `46D1B854FCD507BEB77690DB1914D6B2C84E0D56E5D4A9E07806A9C5AEF4AAB6`.
  (T20a evidence records `5DB7...` for 5d5519b; the APK embeds the git revision, so the
  hash changes per commit even when release inputs are unchanged.)
- QA copy signed with the standard Android debug key (QA only, **not** a release artifact):
  `.dsh/tmp-t20b/bookera-release-qa-20261227.apk`, 23,693,869 bytes,
  sha256 `98024BE19F8B075C34EAAB10D124C1E240010823A2C98190D6E94430FAB865DD`,
  certificate sha256 `c4a103636f460152cf1353b3afca99bf9b41740c75412b6db28d07546bc86094`.
- Benchmark build (debug-signed, release-like, never published):
  `app/build/outputs/apk/benchmark/app-benchmark.apk`, 23,644,590 bytes, sha256
  `D1F0D40525F121E0784CFBBA53F309EDC4CCEFBA27B61B27FB375CA4A2D3F97F`, package
  `app.bookera.benchmark`. Built, **not installed or run yet**.
- Device: emulator-5554, 720x1280, 320 dpi, Android 16 (API 36), versionCode 2, versionName 0.5.0.

## Install over the previous install

Command: `adb -s emulator-5554 install -r .dsh/tmp-t20b/bookera-release-qa-20261227.apk`

```
Performing Incremental Install
Success
Install command complete in 2576 ms
```

No uninstall, no `pm clear`, no data clear. Package state before/after (full dumps in
`t20b-upgrade-package-before.txt` and `t20b-upgrade-package-after.txt`):

| Field | Before | After |
|---|---|---|
| versionCode / versionName | 2 / 0.5.0 | 2 / 0.5.0 |
| firstInstallTime | 2026-12-23 08:15:16 | 2026-12-23 08:15:16 (unchanged) |
| lastUpdateTime | 2026-12-27 12:25:28 | 2026-12-27 13:58:46 |
| codePath | old install dir | new install dir |

## Data preserved

BookEra was cleanly re-launched after the install; all comparisons below are between the
screen immediately before the install and the screen after it.

- **Library order, view and progress:** list view, sort Last opened, same 7 books, same
  progress: Bilingual FictionBook Sample 58%, pg43007-arabic 4%, كلية ودمة 4%,
  طبائع الاستبداد ومصارع الاستعباد 46%, Tribute to Michael Hart 0%,
  BookEra EPUB 3 Sample 75%, عينة EPUB من BookEra 67%.
  Before: `t20b-upgrade-before-library.png`; after: `t20b-upgrade-after-library.png`.
- **Readium highlights and notes:** BookEra EPUB 3 Sample still opens at 75% (Chapter 3:
  Annotations & Locators) with both highlights; Quotes & notes still shows the yellow
  'stored' → 'Selected note' and the blue 'progress' → 'Progress saved note' at 75%.
  Before: `t20b-upgrade-before-notes.png`; after: `t20b-upgrade-after-notes.png`.
- **Settings:** Storage Access Tier A with 'All-files permission granted', Excluded folders
  (0), Language 'System default' — identical before and after.
  Before: `t20b-upgrade-before-settings.png`; after: `t20b-upgrade-after-settings.png`.
- **Library view settings** (List view, Last opened sort) are themselves app settings and
  survived the upgrade.

Not redone for this cleaned state: a fresh backup export/import count check. T20a already
did the backup round-trip (16-book state, backup.json: 16 books, 26 progress rows, 8
annotations, 8 reader routes, 2 page views; settings.json 30 keys). If the T20b plan item
'backup counts before and after' is read literally, export a backup of the current 7-book
state and record its counts as a follow-up.

## Library cleanup (QA fixtures moved to Trash — reversible)

Before the upgrade, the QA/test fixtures were moved to Trash so the store screenshots show a
clean library. Files stay on the device; Trash only hides books. Visible library is now 7
books (list above). Trash contains 10 QA/test entries:

english (TXT), sample (CBZ), sample (PDF), sample (DOCX), BookEra QA Simple EPUB,
arabic (TXT), arabic-windows1256 (TXT), duplicate-of-english (TXT), t13c-scan (PDF),
t13b-arabic (PDF).

Trash screenshots: `t20b-trash-qa-fixtures-1.png`, `t20b-trash-qa-fixtures-2.png`. No real
book was removed; all ten are restorable from Trash. `english` was also moved to Trash, so
there is currently no English TXT in the visible library; read-aloud screenshots should use
Bilingual FictionBook Sample (FB2) in English and pg43007-arabic (TXT) in Arabic.

## Still open for T20b

- 10,000-book benchmark (benchmark APK built; 10,000 TXT files and tar prepared in
  `.dsh/tmp-t20b/`; not installed or measured).
- 16 KB emulator image: none installed; current AVD page size 4096; only
  android-36.1/google_apis_playstore/x86_64 present. User must provide an image if the run
  is to be done.
- Fastlane phone screenshots: en-US has 4 of the planned 7 (`01-library.png`,
  `02-reader-highlights.png`, `03-quotes-and-notes.png`, `04-settings.png`); ar has none yet.
- `verify.ps1 -Task T20`, T20b task checks/Result, blueprint T20 progress, README EPUB line,
  commit/push and PR #4 title/body.

## Human items still open

- T20a: owner signing key (created and backed up twice by the owner), three GitHub secrets,
  signed release build. No release key was created, read or copied here.
- T20b: benchmark numbers review, store texts / Arabic name / screenshots approval, 16 KB
  image if available.
- T23b/T23c/T23d and T14/T17 human checks remain as listed in the task files.
