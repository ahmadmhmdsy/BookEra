# T33 — Bounded memory in long reading sessions

- blueprint: docs/blueprint/tasks.md#t33
- depends: T25, T32
- size: M
- loop-safe: no

## Goal
Long comics and image-heavy EPUBs can be read for hours without an error or running out of memory.

## Requirements
- Comics from content URIs: repeated reads of a page (paging back, bounds, thumbnails) do not use up the 512 MB per-open budget.
- EPUB: opened chapters and their image bytes are evicted from `cachedUnits`; search does not keep every chapter in memory.
- Reproduce each problem with a failing test before changing code.
- Keep the 64 MB per-entry limit and the protection against malicious archives.

## Do not touch
- core/contracts/

## Acceptance
- [auto] The new regression tests fail before the fix and pass after it; verify exits 0
- [device] Paging back and forth through a large comic opened from a content URI shows no "File too large to open"
- [device] An image-heavy EPUB can be read and searched to the end without a crash

## What was wrong
- Every read of a comic page counted against the per-open budget, so paging back used it up. A page now counts once.
- The EPUB engine kept every opened chapter with its pictures. It now keeps 4 chapters and at most 32 MB of picture bytes; texts have their own limit.
- EPUB search loaded pictures it did not need. It now reads text only.
- The page layout kept the decoded pictures of up to 24 chapters. They are now limited to 64 MB, and a picture repeated in a chapter is decoded once.

## Known limit
The chapter being read always stays in memory, so one chapter with very many full-page pictures still holds them all.

## Fail-before results (2026-12-22)
- First fix, on the old code: 5 tests run, 4 failed as expected. The fifth guards the budget for distinct pages and passed.
- Review fixes, on the code before them: 16 tests run, the 4 new ones failed as expected.

## Results
- PASS: `verify.ps1 -Task T33 -ForceTests`, exit 0 (latest `docs/evidence/T33/verify-*.txt`).
- WAITING: both [device] checks. On 2026-12-22 a comic from a content URI was paged with about 256 swipes and no error or crash, but the emulator was overloaded and no pass reached the last page, so this does not count as a pass. The emulator then closed. The task stays `doing` until they pass.
