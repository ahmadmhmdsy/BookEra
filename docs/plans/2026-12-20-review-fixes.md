# Plan — fix the 2026-12-19 review findings

- Date: 2026-12-20, branch `t21a-cleanup`, HEAD `9a84eb4`
- Source: external review `bookera-review-output/2026-12-19/` (ruling.md, audit-findings.md), each claim re-checked
  against the code before it went in here. Line numbers are at `9a84eb4`; re-read before editing.
- Rules: AGENTS.md applies. One task = one commit `<task-id>: <summary>`. No change under `core/contracts/`
  (none of the fixes below needs one: `SpeechState.error` and `engines/common/BookEngineExceptions.kt` are enough).
  No new dependency. No network.

## Order at a glance

| # | Task | What | Findings | Size | Device? |
|---|------|------|----------|------|---------|
| 1 | **T12 (reopen)** | GPLv3 text in repo + APK, About tells the truth, test can fail | #12 | S | yes (About) |
| 2 | **T21a r4** | `DebugMediaPlaybackService` → `app/src/debug` only | ruling | S | yes (release manifest) |
| 3 | **T26** | Gate that can fail: 12 lint errors, lint + counts in verify, skip allowlist, real 3→4 fixture | lint, skip, #11 | M | no |
| 4 | **T25** | Bounded input: ZIP, backup fonts, font import; collision-safe restore; honest partial import | #1 #2 #3 #4 #10 | M | yes (backup) |
| 5 | **T15 fixes** | Open With: grant result, survives recreation, visible failure, stacked-reader hash | #5 #6 #13 #14 | M | yes |
| 6 | **T11 fixes** | Speech: failed voice / first speak visible, per-reader callback, network-voice policy | #7 #8 #9 #15 | M | yes |
| 7 | **T21b close** | Captured StrictMode transcript, your two `[human]` checks, statuses corrected | ruling | S | yes + you |
| 8 | **T27** | 360dp chrome: titles not clipped, top bar not over the page, selection toolbar not over the bar | screenshots | S–M | yes EN + AR |
| 9 | **T22 rescope** | Split into T22a (ReaderViewModel 2,692) and T22b (ReaderScreen 1,315, ReflowCanvasViewer 922, ReaderAnnotationComponents 900) | ruling | board edit now; L later | — |

Steps 1–3 come first because they make the board and the gate honest. Then every later "PASS" means
something. Steps 4–6 are independent of each other: each touches its own files. Step 7 needs you.
Step 8 goes before T13. Step 9 is only a tasks.md edit now; the refactor itself is the existing T22, done later.

Total estimate: about 4–6 focused days, without T22 itself.

---

## 1. T12 reopen — license in the artifact

**Facts:**
- There is no `LICENSE` and no `app/src/main/assets/`.
- `AboutScreen.kt:137` opens `gpl-3.0.txt`. If that fails it falls back to `about_license_notice`, which says
  the license "is bundled inside this app". That is false.
- The About library list is missing Pdfium and Readium, though both are in `app/build.gradle.kts:117-120`.

**Changes:**
- Add `LICENSE` at the repo root and `app/src/main/assets/gpl-3.0.txt`.
  - Copy both from the local canonical text (Git for Windows `gcc-libs/COPYING3`). It is 674 lines, MD5 `d32239bcb673463ab874e80d47fae504`, the same as gnu.org's `gpl-3.0.txt`. No download needed.
- `AboutScreen.kt`:
  - Read the asset and fall back only on an I/O error.
  - Change the fallback text in `values/strings.xml` and `values-ar/strings.xml`, so it no longer claims the license is bundled.
  - Add these library entries:
    - PdfiumAndroid (Apache-2.0), plus PDFium (BSD-3-Clause)
    - Readium Kotlin toolkit (BSD-3-Clause)
    - Coil (Apache-2.0)
  - Check the list against every `implementation(...)` line.
- About uses `LocalContext.current.getString` at line 139. That is one of the 12 lint errors, so fix it here.
- `docs/blueprint/tasks.md`: set T12 back to `doing`, then to `done` after the acceptance below passes.

**Tests:**
- A Robolectric test opens `assets/gpl-3.0.txt` and asserts it contains "GNU GENERAL PUBLIC LICENSE" and
  "Version 3, 29 June 2007".
- Another test asserts the About library list covers each shipped dependency group. Keep it in a small,
  testable `aboutLibraries` list.
- Deleting the asset must turn the test red. Check this once by hand.

**Acceptance:**
- [auto] verify passes.
- [auto] `jar tf` on the debug APK lists `assets/gpl-3.0.txt`.
- [device] About → the license dialog shows the full text. Screenshot in `docs/evidence/T12/`.

## 2. T21a requirement 4 — debug service out of release

**Facts:**
- `DebugMediaPlaybackService` is in `app/src/main/AndroidManifest.xml` and `app/src/main/java/.../data/speech/`.
- `SettingsScreen.kt:95,174` imports it and starts it. It sits behind `BuildConfig.DEBUG` at line 737, but the class still compiles into release.
- `IntentAndForegroundServiceExperimentTest` references it.

**Changes:**
- Move the class to `app/src/debug/java/app/bookera/data/speech/` and add its declaration to the debug manifest.
- Add a small bridge so `SettingsScreen` compiles in both variants without the class:
  - `app/src/main/.../debug/DebugActions.kt` declares `expect`-style hooks with a no-op default.
  - The debug source set supplies the real one.
  - Simplest form: a top-level `startDebugPlaybackService(context): Boolean`, defined in `src/debug` and `src/release` with the same signature.
- Point the experiment test at the debug variant. Unit tests run on debug, so it still compiles.

**Acceptance:**
- [auto] verify passes.
- [auto] `assembleRelease` succeeds, and the release merged manifest has no `DebugMediaPlaybackService`.
- [device] The debug build's Settings developer action still starts the service.

## 3. T26 — a gate that can fail

**Facts:**
- `verify.ps1` runs lint only with `-Lint`.
- `lintDebug` reports 12 errors (11 in `SettingsScreen.kt`, 1 in `AboutScreen.kt`) and 92 warnings.
- `SettingsRepositoryTest` is skipped on Windows (`assumeFalse` at line 31). I added that skip in b2c2750 because of DataStore's file rename on Windows, and the gate doesn't report it.
- The 3→4 migration test in `BackupManagerTest.kt:553-610` builds a made-up v3 schema.

**Changes:**
- Fix the 12 `LocalContextGetResourceValueCall` errors with `stringResource(...)`, or by reading the resources once with `LocalResources.current` in the composable.
- `verify.ps1`:
  - Run `lintDebug` by default; keep `-NoLint` for quick loops.
  - Parse `app/build/test-results/testDebugUnitTest/TEST-*.xml` and print `tests / failures / errors / skipped`.
  - Exit 1 on a skipped test that is not listed in the new `scripts/known-skips.txt` (format: `Class#method — reason`).
  - Keep the contract guard first.
- `SettingsRepositoryTest`:
  - Try once to make it pass on Windows: give each test its own temp dir and close the DataStore scope before cleanup.
  - If it still fails, keep the skip, list it in `known-skips.txt`, and add a T20 note: "run on Linux before release".
- Migration fixture: there is no exported schema (`BookEraDatabase.kt:28` has `exportSchema = false`, and there is no `app/schemas/`). So write the real v3 `CREATE TABLE` statements by hand from the v3 entities in git history (`lastModifiedMs`, `folderPath`, `treeUri`), and turn on schema export for the future. Run `MIGRATION_3_4` through `Room.databaseBuilder(...).addMigrations(...)` in place of a direct `migrate()` call. Keep the v1→v4 chain test in `BookEraDaoTest`.
- Change the `-Lint` mention in `AGENTS.md`/`CLAUDE.md` to the new default.

**Acceptance:**
- [auto] `verify.ps1` exits 0, prints the counts, and reports 0 lint errors.
- [auto] Adding a temporary `@Ignore` makes it exit 1 (checked once by hand, then reverted).

## 4. T25 — bounded input and honest partial import

**Facts:**
- **#1:** `ZipSourceHelper.kt:95,110,115,140,156` and `CbzDocumentEngine.kt:147` read entries with `readBytes()` and no limit.
- **#2:** Backup fonts are limited to 25 MB each (`BackupManager.kt:536`), but there is no limit on how many fonts there are or on their total size (map at `:519`).
- **#4:** `CustomFontImporter.importFromUri` (`:55-64`) reads the whole stream before checking 25 MB.
- **#10:** `restoreFontFromBytes` (`:99-130`) writes `$safeId.$ext` using an id taken from the archive. That overwrites an existing font with the same id, and if validation then fails, `onFailure` deletes the file. So the user's existing font can be lost.
- **#3:** Font and settings restore run after the database transaction commits. A failure there leaves a partial import, and nothing reports it.

**Changes:**
- `engines/common/BoundedRead.kt`: add `InputStream.readBounded(maxBytes): ByteArray`, which throws `BookTooLargeException` as soon as the cap is passed and never allocates more than the cap.
  - `BookTooLargeException` is a new subclass of `BookOpenException` in `BookEngineExceptions.kt`, not under contracts.
  - Limits: 64 MB per entry for images and XHTML, 512 MB cumulative per book open. These are named constants in one place.
- Route every `readBytes()` above through it.
- In ReaderViewModel, map `BookTooLargeException` to the existing corrupted/unreadable error screen, with its own message: "File too large to open". Add the strings in both languages.
- Backup: allow at most 50 fonts and 200 MB total.
  - Reject the whole import with a clear `InvalidBackupArchiveException` message when either limit is passed. The check happens while reading.
  - Keep font entries as they are read, but stop at the limits. The current design (whole fonts in memory) stays, now with a bound; streaming them to temp files is not needed for v1.
- `importFromUri`: use `readBounded(MAX_FONT_BYTES)`.
- `restoreFontFromBytes`:
  - If `$safeId.$ext` exists with different bytes, write to a new id.
  - Write to a temp file first, validate it, then rename it into place. Never delete a file this call did not create.
  - Return the id it actually used, so the settings refer to the right font.
- Partial import:
  - The import result gets `partial: Boolean` and `failedParts: List<String>` ("fonts", "settings").
  - Font and settings steps after the commit are each wrapped in their own try/catch.
  - The UI shows "Partially restored: …" in place of a success or a generic failure. Add the strings in both languages.

**Tests:**
- `BoundedReadTest`: an entry of compressed zeros (high compression ratio) stops at the cap, checked with a counting stream.
- `ZipSourceHelper` and `CbzDocumentEngine`: an over-cap entry gives `BookTooLargeException`.
- `BackupManagerTest`:
  - 51 fonts → rejected.
  - Fonts totalling over 200 MB (simulated with a small cap injected for tests) → rejected.
  - A colliding font id keeps the original bytes and adds a new file.
  - Settings that fail after the commit → `partial = true`, and the database rows remain.
- `CustomFontImporterTest`: an over-cap stream is rejected after reading cap+1 bytes, not the whole stream.

**Acceptance:**
- [auto] verify passes.
- [device] The backup round trip still passes; repeat the T21b steps.
- [device] The corrupted EPUB still shows the error screen.

## 5. T15 fixes — Open With

**Facts:**
- **#5:** The result of `takePersistableReadPermission` is ignored (`ExternalBookIntentOpener.kt:59-61`).
- **#6:** `pendingBookIntent` is a plain `mutableStateOf`, set only when `savedInstanceState == null` (`MainActivity.kt:24-33`). Rotating the screen or a process death before it is used loses the intent.
- **#13:** A failed Open With is only logged (`BookEraApp.kt:444-446`).
- **#14:** Both `onExitReader` lambdas call `setActiveReaderFileHash(null)` (`BookEraApp.kt:352-357,382-387`). That runs even when going back lands on another reader in the stack.

**Changes:**
- #5: `takePersistableReadPermission` returns a Boolean.
  - If it fails, keep the current one-time grant and open the book anyway.
  - Mark the book row as not durable, so the library doesn't show a broken entry later. The simplest version: don't index it as a library book; open it as a transient file.
  - Decide this while implementing, after reading StorageAccessHelper.
- #6: Save the pending intent's data URI in `onSaveInstanceState`, restore it in `onCreate`, and keep the `savedInstanceState == null` check only for the launch intent.
- #13: Show a snackbar, "Couldn't open this file", in both languages, through the existing snackbar host.
- #14: After `navigateUp()`, if the new top route is a reader, set the active hash to that reader's hash. Otherwise set null. Put this in one helper used by both lambdas.

**Tests:**
- `ExternalBookIntentOpenerTest`: a failed grant still opens and is flagged.
- MainActivity recreation with Robolectric `ActivityScenario.recreate()` keeps the intent.
- The exit-reader helper: reader → reader → back keeps the hash of the first reader.

**Acceptance:**
- [device] Open an FB2 from Files, rotate before it loads, and it still opens.
- [device] Opening an invalid file shows the snackbar.
- [device, optional] `am start` with a content URI. This was the item skipped in T21b.

## 6. T11 fixes — speech

**Facts:**
- **#15:** The result of `selectVoiceForLocale` is thrown away (`DefaultSpeechController.kt:640`).
- **#9:** In `enqueueLookahead`, if the first `speak()` fails, the loop breaks, but `isPlaying` / `isSpeaking` stay true. The UI then shows "playing" with no sound.
- **#8:** `onUnitCompleted` is one shared slot on the app-wide controller. Each ReaderViewModel sets it at `:341` and clears it at `:2648`, so stacked readers overwrite each other.
- **#7:** Network voices are sorted last but not excluded.

**Changes:**
- #15: If the voice can't be selected, set `SpeechState(error = "voice_unavailable")` and stop. The reader already has the install-voice sheet (T11); show it for this error.
- #9: If the first enqueue fails (nothing queued), set a not-playing state with `error = "speak_failed"`, and the UI shows a message.
- #8: Replace the single slot with listeners keyed by `fileHash`: `addUnitCompletedListener(fileHash, cb)` and `remove(fileHash)`. The controller calls only the listener for the file being spoken.
- #7, depends on your answer to D1 below: under "no network calls in v1", filter out `isNetworkConnectionRequired` voices. If only network voices exist, treat it as voice unavailable, which shows the install sheet.

**Tests (fake TTS adapter):**
- A select-voice failure gives an error state.
- A first speak failure gives a not-playing state with an error.
- Two readers each get only their own unit-completed callback.
- Only network voices available → voice unavailable.

**Acceptance:**
- [device] Read aloud on English still works.
- [human] The Arabic missing-voice sheet; this is the existing T11 check.

## 7. T21b close — evidence and board

- Recapture StrictMode on the emulator. Write the command, device, timestamp, raw output (even if empty) and line count into `docs/evidence/T21b/strictmode.txt`. Use the ruling's commands section 3, which is fine as written.
- Your two `[human]` checks:
  - Search كتب finds كَتَبَ (T10).
  - The missing-voice sheet (T11), done after step 6.

  I'll file your result with the date and device.
- Fix the T21 progress line: it must not say "T21a done" before step 2. Then mark T10, T11, T15 and T21 done when their acceptance and the steps above are complete.

## 8. T27 — first-contact chrome (360dp)

**Facts, from the T21a/T21b screenshots and what I saw on device:**
- The library title is clipped ("Books & …", "الكتب وال…").
- The reader title is clipped.
- The reader top bar (96% alpha) sits over the first line of the page.
- The text-selection toolbar overlaps the top bar and cuts "Note" to "Not".

**Changes:**
- Shorter titles, or titles that can use two lines. Move secondary actions into overflow on narrow widths.
- The reader top bar either insets the content while visible or uses a solid scrim.
- The selection toolbar is placed below the bar.
- Strings in both languages; start/end only.

**Acceptance:**
- [device] EN + AR screenshots and UI dumps at 360dp in `docs/evidence/T27/`.
- [human] You review them.

## 9. T22 rescope (board only now)

- In tasks.md, split T22 into T22a and T22b:
  - T22a: `ReaderViewModel`, split into collaborators (load, navigation, annotations, search, speech bridge, settings bridge).
  - T22b: `ReaderScreen`, `ReflowCanvasViewer`, `ReaderAnnotationComponents`.
  - Keep the ~800-line target per file, and size it L.
- Do it after steps 1–6, so the speech and Open With changes don't conflict with the split.

---

## Decisions I need from you

- **D1. Network TTS voices.** `decisions.md` says "no network calls in v1". My recommendation: exclude network-required voices in v1 and remove the T20 update check from v1. The review wants a decision by 2026-12-22, with a default if you don't answer. I don't think a deadline is needed, but the decision is.
- **D2. The review's process items.**
  - In this plan: the new task ids T25, T26, T27; T22a/b; a skip allowlist.
  - Not in this plan: fixed calendar dates, the 2027-01-16 "kill criterion" review, and a mandatory frozen-baseline file before T22. My view is that those cost more than they give a one-person project. Say if you want them.
- **D3. Where tasks run.** AGENTS.md says one task per session. I can do steps 1–3 here one after another, each as its own commit, then the rest in later sessions. Or each step in its own session.

## Not in scope (noted, not fixed)

- "Reading now" is empty after a restore, because it uses reading status, not progress. This is a product choice; ask if you want it changed.
- Full cross-store backup rollback (v1.1).
- R8/signing (T20).
