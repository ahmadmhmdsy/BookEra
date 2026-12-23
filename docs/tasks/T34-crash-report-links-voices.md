# T34 — Crash report, links and voice engines

- blueprint: docs/blueprint/tasks.md#t34
- depends: T31, T32
- size: M
- loop-safe: no

## Goal
Problems can be reported offline, links in books work, and installed voice engines are visible.

## Requirements
- An uncaught-exception handler saves the last crash (stack trace, app version, device, Android version; no file names or book text) to app storage. The reader's error screen and Settings → About show "Copy crash report". No network.
- http, https, mailto and tel links in books open in another app after the reader taps and confirms. A message appears when no app can open them.
- Voice engines other than Google's are visible on Android 11+.
- All text in English and Arabic.

## Do not touch
- core/contracts/

## Acceptance
- [auto] Tests for crash-report redaction and external links pass; verify exits 0
- [device] Force a test crash in a debug build → relaunch → "Copy crash report" puts the report on the clipboard
- [device] A web link in a book opens the browser after confirmation
- [human] A second installed voice engine appears in Voices & engines

## Decisions
- The report leaves out every exception message, because a message can hold a file name, a path or book text. It keeps class names and code locations.
- Only the last crash is kept, in `files/crash/last-crash.txt`. Backup is off for the app, so the file stays on the device.
- The error screen shows the button only when a crash was saved. About always shows the card and says when there is no crash.
- Links with other schemes (`file:`, `intent:`, `javascript:`) are ignored.
- The manifest had no `TTS_SERVICE` query. Android 11+ hides other apps' services without one, so it was added.
- The test crash needs no app code: `adb shell am crash app.bookera`.
- Only the first crash of a run is saved. Later ones are side effects of the app going down.
- A web link inside `<sup>` counts as a link, not a footnote. Books often cite sources that way.
- The confirmation shows invisible and text-reordering characters as codes, so an address cannot be disguised.
- Links inside PDF and comic pages stay inactive; those pages have no link support. T13 decides about PDF links.

## Results (2026-12-22)
- [auto] PASS: `docs/evidence/T34/verify-20261222-145649.txt` — 172 tests, 0 failures, 1 allowlisted skip; lint 0 errors, 94 warnings.
- Review: five defects found and fixed (links in `<sup>`, error card clipped on short screens, no test of the real crash wiring, a second crash replacing the report, handlers piling up between tests).
- [device] PASS (2026-12-23): after a forced crash in a debug build, "Copy crash report" put the report on the clipboard, and it was pasted to check; a web link in a book opened Chrome after the question. Evidence in `docs/evidence/T34/`.
- Found on the device and fixed: a book sent from another app opened hidden behind the open library drawer, and Back did not close the drawer. Both have tests that failed on the old code.
- [human] Open.
- Known limit: the error screen offers the last saved crash even if it is old. The report shows its time.
