# T20a release smoke — shrunk release APK on emulator-5554 (2026-12-27)

Result: **PASS** for every check the agent can run locally. CI (release dry run, Android checks
and the two-build Linux compare) is green on `5d5519b`; the T20a release gate stays **open**
only for the owner's signing key, the three GitHub secrets and a signed release build (see
"Reproducibility and CI" and "Still open"). The APK used here is signed with the standard debug
key only so it can be installed over the debug build; it is **not** a distributable release.

## Artifact and environment

- Artifact: `app/build/outputs/apk/release/app-release-unsigned.apk`, 23,640,474 bytes,
  sha256 `5DB7B17B055728184FA3816DAD95B0D7079098F928B8A0849E3A9EC62C828031`.
  Built from this T20a working tree with R8 code shrinking and resource shrinking on.
- Local QA copy (debug key, not release): `.dsh/tmp-t20a/bookera-release-qa.apk`, 23,693,869 bytes,
  sha256 `75ADF1268CB40C038FF2FA35393C24A7B564524F84CDBC035DDC79CAB4348F1E`,
  certificate sha256 `c4a103636f460152cf1353b3afca99bf9b41740c75412b6db28d07546bc86094`
  (the same certificate as the previous debug install, so `adb install -r` upgrades it).
- Device: `emulator-5554`, 720×1280, 320 dpi, Android 16 (API 36). App 0.5.0 (versionCode 2).
- Install: `adb -s emulator-5554 install -r` over the debug build. No uninstall, no `pm clear`.
- Raw build output, permission list, hashes, package timestamps, logcat check and backup
  details: [t20a-release-check-124200.txt](t20a-release-check-124200.txt).

## Build and permissions

- `gradlew.bat assembleRelease` on a clean build: **BUILD SUCCESSFUL in 9m 56s**; mapping at
  `app/build/outputs/mapping/release/mapping.txt` is 91,312,248 bytes. Before this task the
  unsigned release APK was 41,137,929 bytes; after R8 and resource shrinking it is 23,640,474
  bytes (**42.5% smaller**).
- `aapt2 dump permissions` gives exactly the six app permissions plus the AndroidX signature
  permission: `MANAGE_EXTERNAL_STORAGE`, `READ_EXTERNAL_STORAGE` (`maxSdkVersion=32`),
  `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `POST_NOTIFICATIONS`,
  `WAKE_LOCK`, and `app.bookera.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`. There is **no
  INTERNET** and **no ACCESS_NETWORK_STATE**.
- All four native libraries survive in all four ABIs: `libpdfium.so`, `libpdfiumandroid.so`,
  `libdatastore_shared_counter.so`, `libandroidx.graphics.path.so`.
- Licence assets (`assets/licenses/*.txt`, including the full GPLv3) and
  `assets/readium/fonts/OpenDyslexic-Regular.otf` survive resource shrinking.

## Upgrade and kept data

| Check | Result | Evidence |
|---|---|---|
| Install over debug keeps app data | `firstInstallTime=2026-12-23 08:15:16` unchanged; `lastUpdateTime=2026-12-27 12:25:28`; `DEBUGGABLE` flag gone; `HAS_CODE ALLOW_CLEAR_USER_DATA` | [check file](t20a-release-check-124200.txt) |
| Library order and progress before → after | Bilingual FB2 58%, pg43007-arabic 4%, Kalila wa Dimna 4% identical; same list, same sort | [before](t20a-before-library2-122519.png) → [after](t20a-after-upgrade-library-122552.png) |
| Readium progress, highlights, annotations | BookEra EPUB 3 Sample at 75% in Chapter 3, blue “progress” and yellow “stored” highlights unchanged | [before](t20a-before-readium-122419.png) → [after](t20a-release-epub-readium-123057.png) |
| Exported backup contains the kept data | 16 books, 26 progress rows, 8 annotations, 8 reader routes, settings | [check file](t20a-release-check-124200.txt) |

## Every supported format in the shrunk release

| Format / engine | Book | What was seen | Screenshot |
|---|---|---|---|
| PDF (Pdfium) | `sample.pdf` | Page 3 of 5, 50%; page rendered from the cached PDF progress | [t20a-release-pdf](t20a-release-pdf-123508.png) |
| EPUB, built-in reader | BookEra QA Simple EPUB (QA-only 1.7 kB file, imported by Refresh library / scan, not committed) | Route probe kept it on the built-in reader; page 1 of 1; 0% | [t20a-release-epub-builtin](t20a-release-epub-builtin-123021.png) |
| EPUB, Readium | BookEra EPUB 3 Sample | Chapter 3 at 75%; both highlights; search found 1/1 for “locators”; contents sheet; Quotes & notes shows the two saved notes | [reader](t20a-release-epub-readium-123057.png), [search](t20a-release-readium-search-123151.png), [contents](t20a-release-readium-toc-123207.png), [notes](t20a-release-readium-notes-123220.png) |
| EPUB Arabic, Readium | عينة EPUB عربية | RTL text, 67%, Arabic highlight, mirrored bar and Next/Previous | [t20a-release-epub-arabic](t20a-release-epub-arabic-122842.png) |
| EPUB with SVG, Readium | Tribute to Michael Hart | SVG cover artwork rendered in the Readium WebView; 0% | [t20a-release-epub-readium-tribute](t20a-release-epub-readium-tribute-122722.png) |
| TXT English | `english` | Page 2 of 3 in Chapter 18, 7%; text and bookmark control fine | [t20a-release-txt-en](t20a-release-txt-en-123311.png) |
| TXT Arabic | `pg43007-arabic` | Page 1 of 20, 4%; Arabic shaping/RTL, chapter 1 title | [t20a-release-txt-ar](t20a-release-txt-ar-123346.png) |
| FB2 | Bilingual FictionBook Sample | 58%, Arabic tashkeel rendered, saved green highlight intact | [t20a-release-fb2](t20a-release-fb2-122646.png) |
| DOCX | QA DOCX fixture | Opened and rendered formatted content | [t20a-release-docx](t20a-release-docx-123427.png) |
| CBZ | QA CBZ fixture | Page 1 of 12 rendered | [t20a-release-cbz](t20a-release-cbz-123548.png) |

No FATAL EXCEPTION or ANR in `app.bookera` showed up in logcat across the session.

## Background read-aloud (R8 check)

- From the English TXT, Reader actions → Read aloud: sentence 4 / 9, chapter 18, 1.00× speed,
  Pause and Stop controls. UI dump: [t20a-release-readaloud-reader-ui.xml](t20a-release-readaloud-reader-ui.xml);
  screenshots: [controls](t20a-release-readaloud-123652.png), [before reading](t20a-release-txt-en-readaloud-123629.png).
- Pressed HOME while playing. The system media player kept the session with
  “english by Chapter 19: On Quiet Reading and Margins **is playing from BookEra**”, Pause,
  and Previous/Next track. UI dump: [t20a-release-readaloud-notification-ui.xml](t20a-release-readaloud-notification-ui.xml);
  screenshot: [notification](t20a-release-readaloud-notification-123754.png).
- Stop removed the read-aloud overlay and the media controls; the reader had advanced to
  Chapter 19 at 8%. UI dump: [t20a-release-readaloud-stopped-ui.xml](t20a-release-readaloud-stopped-ui.xml).

## About, licences, settings and backup

- About screen: launcher icon, “BookEra 0.5.0 (Build 2)”, privacy and offline pledge.
  [t20a-release-about](t20a-release-about-123942.png).
- Licence dialog loaded the complete GNU GPL v3 text from the asset.
  [t20a-release-licence-dialog](t20a-release-licence-dialog-124039.png).
- Settings opened with Storage Access (“All-files permission granted”), Language, App Theme,
  Read aloud, and Backup & Restore sections. [t20a-release-settings-backup](t20a-release-settings-backup-124900.png).
- Backup export: system save picker saved `BookEra-backup-2026-12-27.zip` (5,771 bytes) to
  Downloads. It contains `backup.json` (schema 1, app 0.5.0 / code 2, 16 books, 26 progress
  rows, 8 annotations, 8 reader routes, 2 page views) and `settings.json` (30 settings keys).
- Backup import & merge: the preview showed the same counts, “Exported 2026-12-27 · BookEra
  0.5.0 (schema v1)” and the merge-by-file-hash note; “Merge & restore” closed back to Settings
  without a crash. Preview UI dump: [t20a-release-backup-import-ui.xml](t20a-release-backup-import-ui.xml).

## Reproducibility and CI

- **Release build comparison:** run
  [52093011543](https://github.com/ahmadhmhmdsy/BookEra/actions/runs/52093011543) on `5d5519b`
  **success** — two clean Linux builds are `IDENTICAL`, APK sha256
  `fa07e9101acd5c843efcba298798031bb12373f246e6a53a12fc63f1b079ec1d`, 569 entries, four native
  libraries in four ABIs, artifact archives 14,596,665 bytes. The earlier T20a run
  [52091137373](https://github.com/ahmadhmhmdsy/BookEra/actions/runs/52091137373) on `e04aef8`
  was also `IDENTICAL` (`dc1fc9e2…`, 569 entries). Details and the per-commit hash note:
  [t20a-release-compare.md](t20a-release-compare.md).
- **Release workflow dry run:** run
  [52093011519](https://github.com/ahmadhmhmdsy/BookEra/actions/runs/52093011519) on `5d5519b`
  **success** — `testDebugUnitTest lintDebug assembleRelease --no-build-cache`:
  `BUILD SUCCESSFUL in 10m 13s`, 92 tasks; the release permission allowlist gate passed; the
  `unsigned` artifact (21,121,150 bytes) carries the unsigned APK, `mapping.txt` and release
  notes. The publish job is skipped on pull requests and on `workflow_dispatch`. Android checks
  run [52093011510](https://github.com/ahmadhmhmdsy/BookEra/actions/runs/52093011510) on the same
  commit also passed.
- **First push and flake:** run
  [52091137419](https://github.com/ahmadhmhmdsy/BookEra/actions/runs/52091137419) failed in
  `testDebugUnitTest` on a 15 s wall-clock timeout in `ReadiumReaderViewModelTest`, while the
  Android checks run [52091137368](https://github.com/ahmadhmhmdsy/BookEra/actions/runs/52091137368)
  passed the same tests. The Release job runs the suite beside R8; `awaitState` now waits 60 s
  (test logic unchanged), and `release.yml` gained `workflow_dispatch` for a dry run without
  signing or publishing (`docs/releasing.md`).
- The release APK embeds `META-INF/version-control-info.textproto` (git revision), so the APK
  hash changes with every commit even when release inputs do not; reproducibility is the
  within-commit match above, not a cross-commit hash.
- Prior evidence: the pre-R8 Linux compare (run 51052734717, T35) was byte-identical. A second
  local Windows build was not compared; T35 already notes that Windows/F-Droid servers are not
  compared (T36 checks that before publishing).

## Still open / not covered

- **Owner (T20a stays open):** create the release key, back it up twice, set
  `RELEASE_KEYSTORE_BASE64`, `RELEASE_KEYSTORE_PASSWORD` and `RELEASE_KEY_ALIAS`, then confirm
  a signed release build. No release key was created, read or copied here; no tag or release was
  published.
- Local QA build is debug-signed and is not the release artifact.
- Emulator is API 36, not a 16 KB page-size image; benchmark, 16 KB and cross-version upgrade
  checks belong to T20b. No real-phone check (T24).
- No CBR support exists yet; scanned PDFs and very large files were not part of this pass.
- Arabic content was exercised in the English UI; the Arabic system locale is a separate pass.
