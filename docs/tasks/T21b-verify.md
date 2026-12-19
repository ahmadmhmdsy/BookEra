# T21b — Device verification of the AI Studio work

- blueprint: docs/blueprint/tasks.md#t21
- depends: T21a
- size: S
- loop-safe: no

## Goal
Confirm on the emulator the checks AI Studio couldn't, and fix anything that fails.

## Setup
- `. .\scripts\env.ps1`; one emulator running (`adb devices`); app installed from T21a.
- Developer section → "Seed test library", then pull-to-refresh in the Library.

## Requirements (one check each; fix failures in the smallest place)
1. **Corrupted EPUB:** create a truncated copy of sample.epub (first 2 KB) on the PC, push it:
   `adb push bad.epub /sdcard/Download/BookEra-test/bad.epub`, rescan, open it. Expected: the
   reader's error screen, no crash.
2. **Backup round trip:** add a highlight + move progress in english.txt; Settings → Export
   backup to Downloads; `adb uninstall app.bookera`; reinstall (`device.ps1 -Install`); seed +
   rescan; Settings → Import backup. Expected: progress and the highlight are back.
3. **Open with:** in the emulator's Files app, open `Download/BookEra-test/sample.fb2` → BookEra
   offered → reader opens on that book.
4. **StrictMode:** `adb logcat -c`, scroll the library for 10 s, then
   `adb logcat -d -s StrictMode`. Expected: no DiskRead/DiskWrite violations on the main thread
   from BookEra code (framework-only lines may be noted, not fixed).
5. **T15 check from adb:** `device.ps1 -OpenUri` is optional here; the Files-app path in 3 is enough.

## Acceptance
- [device] Error screen screenshot for bad.epub; `device.ps1 -Logcat -Task T21b` shows no FATAL EXCEPTION
- [device] UI dump after import shows the restored highlight in Quotes & notes
- [device] Screenshot of the reader opened from the Files app
- [device] StrictMode log saved to `docs/evidence/T21b/strictmode.txt` with no BookEra main-thread disk violations
- [human] Search كتب in arabic.txt (emulator Arabic keyboard; adb can't type Arabic) finds the vowelled word
- [human] Read aloud on arabic.txt with no Arabic voice installed shows the install-voice sheet

## After
Set T10, T11, T12, T15 and T21 to `done` in `docs/blueprint/tasks.md` when their checks pass
(the user confirms the two [human] items).
