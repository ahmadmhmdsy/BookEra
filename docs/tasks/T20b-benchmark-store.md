# T20b — 10,000-book benchmark, 16 KB check, upgrade test and store texts

- blueprint: docs/blueprint/tasks.md#t20
- depends: T23 (T23d), T20a
- size: M
- loop-safe: no

## Goal
Show how BookEra behaves with a 10,000-book library, check the upgrade path and 16 KB page-size
readiness, and prepare the F-Droid store texts and screenshots in English and Arabic.

## Requirements (from the T20 blueprint and release plan)
- A 10,000-book benchmark (macrobenchmark-equivalent) with the device, method and numbers recorded
  in `docs/evidence/T20/`; emulator numbers are for comparison only.
- Run on a 16 KB emulator image **if the user provides one**; otherwise record the current image's
  page size, the alignment evidence and the remaining gap.
- Install the new build over the previous build and keep progress, highlights and settings.
- Fastlane texts and phone screenshots in English (`en-US`) and Arabic (`ar`).

## Plan
- **Benchmark without a new dependency:** add a non-shipping `benchmark` build type to
  `app/build.gradle.kts` (release-like shrinking, debug signing, `applicationIdSuffix = ".benchmark"`)
  so a 10,000-book library can be scanned in its own app data without touching the real install.
  No new library, lock or app dependency is added; the app that ships is unchanged. The benchmark
  APK is debug-signed and never published.
- **10,000 books:** generate 10,000 small, unique TXT files with predictable titles
  (`Benchmark Book 00001` … `10000`), tar them, push the tar to the emulator,
  extract under `/sdcard/Download/BookEra-10k-bench/`, grant all-files access to
  `app.bookera.benchmark` and scan. Measure on the same emulator: scan time, cold and warm
  library start (`am start -W`), scroll frame stats (`dumpsys gfxinfo`), search latency,
  and memory (`dumpsys meminfo`). Capture a small-library baseline first. Remove the generated
  files and uninstall the benchmark variant afterwards; the real app's library and data stay
  untouched (verify its book count/progress before and after).
- **16 KB:** recheck `getconf PAGE_SIZE`, list installed system images/AVDs, check the release
  APK's zip/LOAD alignment if a tool is available, and record whether a 16 KB image is present.
  Do not start, stop or wipe an emulator; if no 16 KB image exists, the device run stays open for
  the user to provide one (T20b is not marked done while that requirement is unmet).
- **Upgrade:** rebuild the QA-signed release copy from the current tree, install with
  `adb install -r` over the existing release QA install, and confirm library order, progress,
  Readium highlights, settings and backup counts before and after; no uninstall, no data clear.
- **Fastlane:** add `fastlane/metadata/android/en-US/` and `ar/` with `title.txt`,
  `short_description.txt`, `full_description.txt`, `changelogs/<versionCode>.txt` and
  `images/phoneScreenshots/`; write descriptions that match the privacy statement and the
  Arabic name the owner is reviewing (T23d open item). Capture current screenshots from the release
  QA build in English and in Arabic (system locale), avoiding QA-only filenames where possible.
- Record everything under `docs/evidence/T20/` (benchmark commands + numbers, fastlane checks,
  screenshots, upgrade check) and update T20 progress.

## Files likely touched
- `app/build.gradle.kts` (benchmark build type only; release/debug outputs unchanged)
- `fastlane/metadata/android/en-US/`
- `fastlane/metadata/android/ar/`
- `docs/blueprint/tasks.md`
- `docs/evidence/T20/`
- possibly a short note in `docs/releasing.md` or `CONTRIBUTING.md` about benchmark/F-Droid metadata

## Tests and checks
- [x] [auto] `.\scripts\verify.ps1 -Task T20` PASS — `docs/evidence/T20/verify-20261230-142116.txt` (contracts-check OK, assembleDebug OK, 314 tests 0 failures 0 errors 1 allowlisted skip, lint 0 errors 102 warnings); release/debug outputs unchanged by the benchmark build type (release APK 23,640,474 bytes, benchmark APK only in `app/build/outputs/apk/benchmark/`).
- [x] [device] 10,000 generated books scanned in the isolated benchmark app; scan, start, scroll, search and memory numbers recorded in `docs/evidence/T20/t20b-benchmark.md`; real library/data unchanged (7 books, 0 %, same order before and after; `firstInstallTime`/`lastUpdateTime` unchanged). Done 2026-12-30 on `Small_Phone` / `emulator-5554`.
- [x] [device] 16 KB emulator image run — **PASS 2027-01-01** on a new dedicated `BookEra_16k` AVD (`system-images;android-36;google_apis_playstore_ps16k;x86_64` rev 7, `getconf PAGE_SIZE` = 16384): QA-signed 1.0.0 release copy installed; library scan, EPUB EN, EPUB AR (RTL), PDF (PDFium), TXT, FB2 and read-aloud start all worked; crash buffer empty; `zipalign -c -P 16` passes on the 1.0.0 QA copy, 64-bit .so 16 KB aligned (32-bit pdfium 4 KB). Physical 16 KB device and Play pre-launch report remain `[human]` — `docs/evidence/T20/t20b-16kb-pagesize-check.md`, `t20b-16kb-*.png`, `t20b-16kb-smoke-info.txt`. Extra API 30 smoke on Tinydroid (third-party compatibility layer; cannot test 16 KB): `docs/evidence/T20/t20b-tinydroid-api30-smoke.md`.
- [x] [device] QA release install over the previous install keeps progress, highlights, settings and book order — PASS 2026-12-27, `docs/evidence/T20/t20b-upgrade-check.md` (before/after dumps and screenshots; `firstInstallTime` unchanged). Not repeated 2026-12-30 because the shared emulator was wiped/reused by another session before this resume; the T20b state was rebuilt fresh on `Small_Phone`.
- [x] [auto] Fastlane files exist for en-US and ar with required limits/locales and screenshots; no secrets or signing material included — `docs/evidence/T20/t20b-fastlane-check.md` (7 en-US + 6 ar phone screenshots, texts within Play limits).
- [ ] [human] Benchmark numbers reviewed; store texts, Arabic name and screenshots approved; physical 16 KB device run, Play pre-launch report and audible read-aloud output on a 16 KB device checked by the owner.
- [x] [auto] 16 KB static checks: `zipalign -c -P 16 -v 4` passes on the 1.0.0 QA release copy; ELF `PT_LOAD p_align` = 16384 for all 64-bit libs (`arm64-v8a`, `x86_64`), 4096 for 32-bit `libpdfium*.so` — `docs/evidence/T20/t20b-16kb-pagesize-check.md`.

## Result (2026-12-30, claude-code)
- Benchmark, 16 KB gap record, fastlane texts and all remaining screenshots are done; evidence in
  `docs/evidence/T20/` (`t20b-benchmark.md`, `t20b-16kb-pagesize-check.md`,
  `t20b-fastlane-check.md`, `t20b-upgrade-check.md`, `verify-20261230-142116.txt`).
- **T20b remains open (not done)** because the 16 KB page-size device run cannot be checked without
  a 16 KB system image, and the `[human]` approvals are still pending.
- This session's T20b device work (benchmark + screenshots) ran on a recreated 7-book library on
  `Small_Phone` (QA release APK, fresh install) because the original emulator state was wiped by
  another session; the Dec 27 upgrade check evidence is unchanged.
- Notes: 32-bit `libpdfium.so`/`libpdfiumandroid.so` report 4 KB `p_align` (64-bit ABIs are 16 KB
  aligned); the benchmark build hides Diagnostics (debug-only), so the scan time is external
  wall-clock; `pg43007-arabic` (TXT) appears as a filename title in the en-US library screenshot.

- **16 KB emulator run closed 2027-01-01:** the user asked to install a 16 KB image and run the
  smoke (and to also try Tinydroid for an extra API 30 smoke). `ps16k` image
  `system-images;android-36;google_apis_playstore_ps16k;x86_64` was installed; new AVD
  `BookEra_16k` booted headless on port 5584, verified `PAGE_SIZE` 16384, ran the 1.0.0 release
  QA copy (debug-signed, built from `5ed403e`; no release key touched) through all five fixtures
  plus read-aloud start — PASS, no crash/native errors; AVD stopped afterwards; `Small_Phone`/
  `Nawa_Phone` untouched. Tinydroid v0.11.5 (PolyForm Noncommercial; API 30 compat layer, no
  kernel) passed the same five-format smoke with the debug build; it cannot test 16 KB.
  T20b still open only for the `[human]` approvals above (physical 16 KB device, Play pre-launch
  report, audible read-aloud, benchmark/store text review); T20c not started.

## Do not touch
- `core/contracts/`
- Any signing key, keystore, `local.properties`, `.env` or credential file
- Real library data (no uninstall, no `pm clear`); do not uninstall other apps or touch `emulator-5580`
- `emulator-5554` state other than installs/scans/screenshots needed for T20b

## Notes for the agent
- The benchmark build type is a measuring tool, not a release channel; never publish an APK built
  from it. It is R8-shrunk like `release` but signed with the debug key, and is only installed on
  the test emulator.
- 10,000 generated files should live only in the benchmark folder and be deleted before the real
  app is next launched or scanned; if the real app auto-scans them, remove them from its library
  with a rescan after deletion and confirm its counts return to the pre-benchmark state.
- A 16 KB `ps16k` image is now installed (`system-images;android-36;google_apis_playstore_ps16k;x86_64`,
  AVD `BookEra_16k`) after the user's OK on 2027-01-01; do not download more images or start/stop
  emulators without the user. The default AVDs (`Small_Phone`, `Nawa_Phone`) are 4 KB images.
- Keep store text modest and factual: no unverified claims, no "ReadEra" keyword bait, no network
  promises beyond the manifest-backed "no internet permission" statement.