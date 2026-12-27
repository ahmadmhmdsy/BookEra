# T20a — Release hardening: R8 shrinking, signing setup and permissions

- blueprint: docs/blueprint/tasks.md#t20
- depends: T23 (T23d)
- size: M
- loop-safe: no

## Goal
Make the release APK the real thing: shrunk by R8 with safe keep rules, signed only with a key the owner creates and backs up, and carrying only the permissions BookEra uses.

## Requirements (from the T20 blueprint split)
- T20a: R8 shrinking with keep rules for native libraries; release signing with a key the user creates, stores and backs up twice (never the agent); remove unused permissions. The build stays reproducible.
- T20 acceptance relevant here: `gradlew assembleRelease` succeeds (signing config provided by the user); the shrunk release APK installs and opens every supported format; an upgrade install keeps user data.
- Release gate: the release APK has no internet permission and no unused permission.

## What stays the owner's job
- Create the signing key, keep two offline backups, and give GitHub the three secrets (`RELEASE_KEYSTORE_BASE64`, `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS`). Steps are in `docs/releasing.md`. No agent creates, reads or copies the release key.
- Approve publishing (T20c).

## Plan
- Enable R8 code shrinking and resource shrinking for the release build; keep the release build non-debuggable.
- Keep rules in `app/proguard-rules.pro` for JNI (`io.legere.pdfiumandroid`, native methods), Readium's `@JavascriptInterface` WebView bridge, and any reflection boundary the release device pass proves necessary. Do not keep whole libraries without a reason.
- Remove the unused `ACCESS_NETWORK_STATE` that Media3 ExoPlayer (pulled in by Readium) merges into the manifest; BookEra never streams. Keep the six permissions the app uses (`MANAGE_EXTERNAL_STORAGE`, `READ_EXTERNAL_STORAGE` maxSdk 32, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `POST_NOTIFICATIONS`, `WAKE_LOCK`) and the AndroidX signature permission.
- Keep signing in the isolated publish job in `.github/workflows/release.yml`: the build job still builds unsigned; only the publish job sees the owner's key. Add an exact permission allowlist check to the build job so the release gate is enforced, not just documented.
- Make `.github/workflows/release-compare.yml` also run on pull requests that change the release build (manifest, R8 rules, build file, dependency versions, comparison script) so the reproducibility claim is retested after R8.
- Verify locally: release build once (record size and hash; the two-clean-build compare runs in Linux CI); `aapt2 dump permissions`; mapping/keep report; then install a debug-key-signed copy of the shrunk release APK over the debug app on `emulator-5554` and check every format, background read-aloud, backup export/import and data kept.
- Record all commands, sizes, hashes, permission lists, screenshots/UI dumps and logcat checks under `docs/evidence/T20/`.

## Files likely touched
- `app/build.gradle.kts`
- `app/proguard-rules.pro`
- `app/src/main/AndroidManifest.xml`
- `.github/workflows/release.yml`
- `.github/workflows/release-compare.yml`
- `docs/releasing.md`
- `docs/blueprint/tasks.md`
- `docs/evidence/T20/`

## Tests and checks
- [x] [auto] `.\.\scripts\verify.ps1 -Task T20` still PASS (debug build, unit tests, lint).
- [x] [auto] `.\.\gradlew.bat assembleRelease` succeeds; R8 mapping and shrinking output exist; APK contains the four native libraries.
- [x] [auto] `aapt2 dump permissions` equals the allowlist (no `INTERNET`, no `ACCESS_NETWORK_STATE`).
- [x] [auto] Two clean release builds in the Linux CI compare identical with `scripts/compare-apks.py` (retested after R8): runs 52091137373 and 52093011543, both `IDENTICAL`.
- [x] [device] Debug-key-signed release QA APK installs over the debug install (same debug signature) without clearing data; library progress/settings remain.
- [x] [device] Every supported format opens in the shrunk release APK: PDF, EPUB (own and Readium), TXT (English and Arabic), FB2, DOCX, CBZ.
- [x] [device] Background read-aloud, a Readium book with its decorations/search/contents, About/licence dialog, and backup or settings paths touched by R8 still work; logcat has no FATAL/ANR.
- [ ] [human] Owner creates the signing key, backs it up twice, sets the GitHub secrets, and confirms a signed release build; T20a stays open until then.

## Result (2026-12-27, dsh)

- **Build:** `gradlew.bat assembleRelease` clean: 9m 56s; unsigned release APK 23,640,474 bytes (pre-R8 41,137,929 bytes, **42.5% smaller**), R8 mapping 91,312,248 bytes; all four native libraries for four ABIs, licence assets and OpenDyslexic kept.
- **Permissions:** `aapt2 dump permissions` shows only the six app permissions (with `READ_EXTERNAL_STORAGE` capped at 32) and the AndroidX signature permission; no `INTERNET`, no `ACCESS_NETWORK_STATE`. The `release.yml` build job now fails if the manifest or built APK contains anything outside that allowlist.
- **Device:** the QA copy signed with the standard debug key (not a release key) installed with `adb install -r` over the debug build: `firstInstallTime` unchanged, `DEBUGGABLE` gone, library/progress/highlights/settings kept. PDF, built-in EPUB, Readium EPUBs (English, Arabic, SVG), English and Arabic TXT, FB2, DOCX and CBZ opened; Readium decorations/search/contents/notes worked; background read-aloud reached the media notification after HOME and stopped cleanly; About, full GPLv3 licence, Settings, scan and backup export/import worked; no FATAL/ANR. See [t20a-release-smoke.md](../evidence/T20/t20a-release-smoke.md) and [t20a-release-check-124200.txt](../evidence/T20/t20a-release-check-124200.txt).
- **Automatic checks:** `verify.ps1 -Task T20` PASS: 314 tests, 0 failures, 0 errors, 1 allowlisted skip; lint 0 errors, 102 warnings ([t20a-verify-20261227-124803.txt](../evidence/T20/t20a-verify-20261227-124803.txt)).
- **CI (on `5d5519b`, all green):**
  - Release build comparison run [52093011543](https://github.com/ahmadhmhmdsy/BookEra/actions/runs/52093011543): **success**, `IDENTICAL`, APK sha256 `fa07e9101acd5c843efcba298798031bb12373f246e6a53a12fc63f1b079ec1d`, 569 entries, artifacts 14,596,665 bytes. First T20a run [52091137373](https://github.com/ahmadhmhmdsy/BookEra/actions/runs/52091137373) on `e04aef8` was also `IDENTICAL` (`dc1fc9e2…`). The hash differs between commits because the APK embeds the git revision in `META-INF/version-control-info.textproto`. Details: [t20a-release-compare.md](../evidence/T20/t20a-release-compare.md).
  - Release dry run [52093011519](https://github.com/ahmadhmhmdsy/BookEra/actions/runs/52093011519): **success** — `testDebugUnitTest lintDebug assembleRelease --no-build-cache` `BUILD SUCCESSFUL in 10m 13s`, 92 tasks; permission allowlist gate passed; `unsigned` artifact 21,121,150 bytes (APK + mapping + notes); publish skipped. Android checks [52093011510](https://github.com/ahmadhmhmdsy/BookEra/actions/runs/52093011510) passed on the same commit.
  - The first Release run [52091137419](https://github.com/ahmadhmhmdsy/BookEra/actions/runs/52091137419) failed `testDebugUnitTest` on a 15 s wall-clock timeout in `ReadiumReaderViewModelTest` while Android checks [52091137368](https://github.com/ahmadhmhmdsy/BookEra/actions/runs/52091137368) passed; the Release job runs the suite beside R8. `awaitState` now waits 60 s with unchanged test logic, and `release.yml` has `workflow_dispatch` for a dry run without signing/publishing (`docs/releasing.md`).
- **Still open:** owner signing key + two backups + three GitHub secrets + signed release build (`[human]`). No release key was created, read or copied; no tag or release was pushed. T20a stays open until the owner signs off.

## Do not touch
- `core/contracts/`
- Any signing key, keystore, `local.properties`, `.env` or credential file
- App features or UI outside what R8/permission wiring needs
- `emulator-5580` or other apps' data

## Notes for the agent
- The release APK used for local device QA is signed with the existing debug key only to make it installable; it is not a distributable release. Never commit it or present it as the release.
- `PdfiumAndroid` already ships consumer keep rules in its AAR; the project rules stay explicit so the JNI boundary is visible and survives a dependency change.
- Only an install signed with the same key can update an installed copy. A signature mismatch fails `adb install -r`; do not uninstall the app or clear its data to work around it.
- R8 can turn a missing reflection rule into a runtime crash that unit tests cannot see; use the emulator pass and logcat before calling it done.
- The Release workflow runs the unit suite in the same Gradle invocation as R8/lint, so it is slower than Android checks; keep any wall-clock wait in tests generous (the Readium `awaitState` wait is 60 s) and re-run the dry run after a timing-only fix.
