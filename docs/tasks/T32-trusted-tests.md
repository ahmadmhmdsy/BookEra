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

## Rules for new UI tests
- Use `androidx.compose.ui.test.junit4.v2.createComposeRule`.
- Take rule orders from `TestRuleOrder`; close databases in `CloseAppDataRule`, never in `@After`.
- Wait for a condition, never `sleep`.

## Results (2026-12-22, Windows)
- PASS: 10 forced full runs in a row (`verify.ps1 -ForceTests -NoLint`), 139 tests each, 0 failures, 1 allowlisted skip: `docs/evidence/T32/verify-20261222-125928.txt` to `verify-20261222-131133.txt`.
- PASS: full check with lint, exit 0: `verify-20261222-131530.txt`.
- An earlier set was dropped: its run 5 ended with "Gradle build daemon has been stopped: stop command received", sent from outside these runs. No test had failed. Fixes from the review followed, so the 10 runs were done again on the final code.
- NOT RUN: the Linux workflow, which also covers `SettingsRepositoryTest` on Linux. The task stays `doing` until it passes.

## Linux workflow (draft, not added: needs the user's OK)
`.github/workflows/android.yml`:

```yaml
name: Android checks
on:
  push:
    branches: [main]
  pull_request:
permissions:
  contents: read
concurrency:
  group: ${{ github.workflow }}-${{ github.ref }}
  cancel-in-progress: true
jobs:
  check:
    runs-on: ubuntu-latest
    timeout-minutes: 45
    steps:
      - uses: actions/checkout@v7
      - uses: actions/setup-java@v6
        with:
          distribution: temurin
          java-version: "21"
          cache: gradle
      - run: bash ./gradlew assembleDebug testDebugUnitTest --rerun lintDebug --console=plain
      - name: No test may be skipped on Linux
        run: |
          ls app/build/test-results/testDebugUnitTest/TEST-*.xml
          if grep -l '<skipped' app/build/test-results/testDebugUnitTest/TEST-*.xml; then exit 1; fi
      - uses: actions/upload-artifact@v7
        if: failure()
        with:
          name: reports
          path: |
            app/build/reports/
            app/build/test-results/
```
