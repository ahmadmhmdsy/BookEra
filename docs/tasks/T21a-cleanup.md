# T21a — Clean local build and app identity

- blueprint: docs/blueprint/tasks.md#t21
- depends: T00–T12
- size: M
- loop-safe: no

## Goal
The AI Studio export builds cleanly on this machine with `gradlew.bat`, under BookEra's own
package name, without AI Studio-only build parts.

## Already done during setup (don't redo)
- Git baseline commit of the untouched export.
- `gradlew.bat` added (Gradle 9.3.1 wrapper, same as `gradlew`).
- Debug build no longer needs `debug.keystore` in the project root (uses the standard Android debug key).
- Scripts in `scripts/`, AGENTS.md, blueprint in `docs/blueprint/`.

## Requirements
1. **First build:** `. .\scripts\env.ps1` then `.\scripts\verify.ps1 -Task T21a`. Fix only toolchain
   problems (e.g. missing SDK platform 37: accept licenses/let Gradle install it, or ask the user).
   Record the starting test count.
2. **Identity:** in `app/build.gradle.kts` set `namespace = "app.bookera"` and
   `applicationId = "app.bookera"`. Move `app/src/main/java/com/example/MainActivity.kt` to
   `app/src/main/java/app/bookera/MainActivity.kt` (package `app.bookera`). Replace every
   `import com.example.R` → `import app.bookera.R` and `com.example.BuildConfig` →
   `app.bookera.BuildConfig` in `src/main` and `src/test`. Update test files that live under
   `com/example`. Delete `com/example/ui/theme/{Color,Theme,Type}.kt` (unused) and the template
   tests `ExampleUnitTest.kt`, `ExampleRobolectricTest.kt`, `ExampleInstrumentedTest.kt`.
3. **AI Studio build parts:** remove the secrets plugin and `secrets {}` block, the
   google-services plugin, its `import` and `googleServices {}` block (app and root build files),
   and the unused version-catalog entries (Firebase, camera, Retrofit/OkHttp/Moshi,
   play-services-location, accompanist, credentials, googleid, secrets, google-services).
   Remove the release `signingConfig` that reads env vars (T20 adds real signing). Delete
   `metadata.json` and `.env.example`.
4. **Debug-only code:** move `data/speech/DebugMediaPlaybackService.kt` to `app/src/debug/java/...`
   with its `<service>` entry in `app/src/debug/AndroidManifest.xml`; the Settings developer
   section must still compile in release (guard the reference, e.g. via a debug-only helper).
   Delete `PdfiumDebugScreen.kt` and `ReadiumEpubDebugScreen.kt` (unreachable; the libraries stay
   for T13/T14).
5. **Privacy:** `android:allowBackup="false"`; remove `fullBackupContent`/`dataExtractionRules`
   attributes and their XML files. Add a decision row to decisions.md: "Android cloud backup off
   (offline product; users back up with BookEra's ZIP export)".
6. **No blocking close:** replace `runBlocking` in `PdfOpenedDocument.close()` and the CBZ engine's
   close with non-blocking cleanup (release on Dispatchers.IO via an engine-owned scope, guarded
   by the existing mutex).

## Files likely touched
- `app/build.gradle.kts`, `build.gradle.kts`, `gradle/libs.versions.toml`
- `app/src/main/AndroidManifest.xml`, new `app/src/debug/AndroidManifest.xml`
- `app/src/main/java/com/example/MainActivity.kt` → `app/src/main/java/app/bookera/MainActivity.kt`
- ~10 files importing `com.example.R` / `BuildConfig` (main and test)
- `engines/pdf/PdfDocumentEngine.kt`, `engines/comic/CbzDocumentEngine.kt`
- `ui/screens/settings/SettingsScreen.kt`

## Do not touch
- `core/contracts/`
- Behavior of any screen

## Acceptance
- [auto] `.\scripts\verify.ps1 -Task T21a` exits 0; unit test count = starting count minus the 2 deleted example unit tests
- [auto] `git grep -n "com.example" -- app/src gradle *.kts` returns nothing
- [auto] `git grep -n -E "secrets|google-services|firebase" -- app/build.gradle.kts build.gradle.kts` returns nothing
- [device] `.\scripts\device.ps1 -Install -Launch -Task T21a` then `-Screenshot -Name launch`: the Library opens (package `app.bookera`)
- [device] `.\scripts\device.ps1 -Logcat -Task T21a` reports no FATAL EXCEPTION

## Notes for the agent
- The app ID change installs BookEra as a new app; the old `com.aistudio.bookera.kqztxm` copy can
  stay on the emulator (don't uninstall it; tell the user).
- Commit in two steps: "T21a: build + identity" and "T21a: AI Studio leftovers, debug-only code, privacy".
