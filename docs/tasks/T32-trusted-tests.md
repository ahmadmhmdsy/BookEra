# T32 — Tests that can be trusted

- blueprint: docs/blueprint/tasks.md#t32
- depends: T26
- size: M
- loop-safe: no

## Goal
The same code gives the same test result every time, on Windows and on Linux.

## Requirements
- Find the cause of the two intermittent failures in `ReaderErrorHandlingTest` (licence dialog, 30 s wait; transient content URI, 5 s wait) and fix it; raising the timeout alone is not a fix.
- `verify.ps1` gets a switch that forces tests to run instead of using cached results.
- GitHub Actions on Linux: debug build, unit tests, lint. Ask the user before adding the workflow.
- `SettingsRepositoryTest` runs and passes on Linux; its Windows skip stays allowlisted.
- Set `versionName` to 0.5.0; `versionCode` always increases.

## Do not touch
- core/contracts/

## Acceptance
- [auto] 10 forced full test runs in a row pass on Windows (evidence in docs/evidence/T32)
- [auto] The Linux workflow passes
- [auto] `.\scripts\verify.ps1` exits 0

## What made the tests unreliable
- The v1 Compose test rule resumes effects on worker threads, so an update could be missed (the licence dialog). The v2 rule resumes them on the test thread.
- Teardown closed the database while the app was still saving or scanning. `CloseAppDataRule` now closes it after the Compose rule has ended and the background work is finished.
- Compose's main dispatcher is shared by the whole process and stayed stuck when Robolectric reset the looper with a callback pending. `ComposeUiDispatcherRule` empties it before and after each test.
- Tests shared one settings file, and Windows refuses to rename over a file that is open. They now use `InMemoryPreferencesDataStore`.
- `BookEraAppRestoreTest` pressed "next" before the chapter had been split into pages for the real screen. It now waits for the page count.

## Found later in the Release workflow (2026-12-31)
- `PdfReaderTest`, locked book: an app bug, not a slow machine. When a password was checked within one frame the password card stayed on screen with the wrong password in it, and the next attempt was typed after it. The card now empties the field with each attempt (`ReaderPasswordCardTest`).
- `PageViewReaderTest`, split spreads: also an app bug. Turning back to the last saved page while a newer page was still being written left the newer page saved, so the book reopened at the wrong place. `ReaderProgressSaver` now records the position before it writes it (`ReaderProgressSaverTest`).
- `BackupManagerTest` reported an error left by an earlier test. It and six other tests still closed the database in `@After`; they now use `CloseAppDataRule`. The error text was not in the log, so this cause is the likely one, not a proven one.
- The Release workflow ran the tests beside R8, which made both faults far more likely. It now runs them first. Test failures print their full error and the Release workflow keeps its reports.

## Rules for new UI tests
- Use `androidx.compose.ui.test.junit4.v2.createComposeRule`.
- Take rule orders from `TestRuleOrder`; close databases in `CloseAppDataRule`, never in `@After`.
- Wait for a condition, never `sleep`.

## Results (2026-12-22, Windows)
- PASS: 10 forced full runs in a row (`verify.ps1 -ForceTests -NoLint`), 139 tests each, 0 failures, 1 allowlisted skip: `docs/evidence/T32/verify-20261222-125928.txt` to `verify-20261222-131133.txt`.
- PASS: full check with lint, exit 0: `verify-20261222-131530.txt`.
- An earlier set was dropped: its run 5 ended with "Gradle build daemon has been stopped: stop command received", sent from outside these runs. No test had failed. Fixes from the review followed, so the 10 runs were done again on the final code.
- PASS: the Linux workflow (`.github/workflows/android.yml`), run 51045312495 on commit 1b54922: debug build, all unit tests, lint, and no skipped test, so `SettingsRepositoryTest` ran on Linux too.
- The first Linux run found one more timing problem, in `LibraryUiTest`: the test did not wait for the list to reload after a section change. Fixed in 1b54922.
