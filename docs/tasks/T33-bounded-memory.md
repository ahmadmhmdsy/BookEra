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
- [device] PASS (2026-12-23), comic from a content URI: paged from page 60 to page 1 and back without an error; memory 152–198 MB (`docs/evidence/T33/comic-paging.txt`).
- [device] PASS (2026-12-23), a 207 MB EPUB full of pictures: read and searched to the end without a crash; memory 205–365 MB (`docs/evidence/T33/epub-reading.txt`).
- Two faults found on the device and fixed, each with a test that failed on the old code:
  - Fast page turns in a comic could jump back to an earlier page.
  - A zipped book from a content URI was read again from the start for every entry, so the large EPUB took about 38 s to open. The book now keeps one temporary copy in `cacheDir/open-books/` while it is open; opening takes about 7 s. The copy is deleted when the book closes, and copies left by a killed process are deleted the next time a book is opened this way.
- Found in review and fixed: leaving a book while it was still opening left the temporary copy or the open file behind. Both cases have tests that failed on the old code.
- Known limit: when there is no space for the temporary copy, the book is reported as damaged.
