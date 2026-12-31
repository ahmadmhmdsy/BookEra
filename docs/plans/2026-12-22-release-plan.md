# BookEra release plan: from today to v1.0 and after

Written 2026-12-22. Status: **approved 2026-12-22**. Task ids in `tasks.md`: R1 = T32, R2 = T33, R3 = T34, R4 = device checks of T29–T31, R5 = T35, R6 = T36.

## Your decisions (2026-12-22)

| Topic | Decision | Effect on the plan |
|---|---|---|
| Publishing | GitHub Releases + F-Droid | Linux builds, reproducible builds and store texts join v1.0 |
| First public release | Wait for the full v1.0 | v0.5 to v0.9 are internal versions, with no GitHub Release |
| EPUB | Own reader + Readium for complex and fixed-layout books | Resolves the open question in T14 |
| Testing | Emulator throughout; your phone last | The phone round is the last gate, with room for fixes after it |

## Facts that shape the plan

1. **F-Droid probably can't take the app right away.** Its policy asks for at least 6 months of active public development, unless the app "has been proven to have some users" (other exceptions don't seem to apply). The GitHub repo was created on 2026-12-21, so the 6-month mark is about **2027-06-21**. v1.0 goes to GitHub first; F-Droid follows. [Policy](https://f-droid.org/docs/Inclusion_Policy/)
2. **The PDF library is an open F-Droid question.** PdfiumAndroid 2.0.3 ships a prebuilt `libpdfium.so` that its maintainer takes from another project's builds ([issue 39](https://github.com/johngray1965/PdfiumAndroidKt/issues/39)). F-Droid allows freely licensed binaries from trusted Maven repositories, but whether reviewers accept this one is unknown. Ask before T13, not after.
3. **One signature for both channels needs reproducible builds.** F-Droid can ship your signature only if its build is identical to yours. Otherwise people cannot update from one channel to the other without reinstalling. [Reproducible builds](https://f-droid.org/docs/Reproducible_Builds/)
4. **Android developer verification.** Enforcement began on 2026-09-30 in Brazil, Indonesia, Singapore and Thailand for participating stores. A wider rollout from January 2027 is [reported](https://www.androidauthority.com/android-sideloading-rules-developer-verification-global-3737188/), widening over time. Once it reaches a user, an unregistered APK needs a one-time setup with a 24-hour wait. Registering costs $25 with ID and proof of address; the free account is limited to 50 devices. [FAQ](https://developer.android.com/developer-verification/guides/faq)
5. **16 KB memory pages: no known blocker, not yet run.** The APK passes the zip and LOAD alignment checks. A stricter check (RELRO end) is not aligned in any of its 64-bit libraries. For the two PDF libraries the maintainer [explains](https://github.com/johngray1965/PdfiumAndroidKt/issues/56) why this is still within Android's rules. Confirm by running on a 16 KB emulator image.

## Version map

Each row in the version sections is about one agent session, following the one-task-per-session rule.

| Version | Theme | Tasks | Public? |
|---|---|---|---|
| v0.5 | Trustworthy base | R1 to R5 | No |
| v0.6 | Code split | T22a, T22b | No |
| v0.7 | Real PDF | T13a, T13b, T13c | No |
| v0.8 | Full EPUB | T14a, T14b | No |
| v0.9 | Background read-aloud | T17 | No |
| v1.0-rc | Release quality, then your phone | T23b to T23d, T20a, T20b, T24 | No |
| **v1.0** | First public release | T20c | **GitHub** |
| v1.0.x | Fixes and F-Droid | R6 | **F-Droid** |
| v1.1 | Convenience | T16, T19 | Yes |
| v1.2 | More formats | T18 | Yes |

`versionName` currently says 1.0. It should become 0.5.0 in R1 and rise with each version; `versionCode` always increases.

### v0.5: trustworthy base

| Task | Work | Done when |
|---|---|---|
| R1 | Fix the two timing-dependent tests in `ReaderErrorHandlingTest`; make verify able to force a real test run; add Linux CI on GitHub Actions | 10 forced runs in a row pass on Windows; CI passes on Linux, including `SettingsRepositoryTest`, which is skipped on Windows |
| R2 | Comics: repeated page reads must not use up the 512 MB limit. EPUB: stop keeping every opened chapter's images in memory | Regression tests written first and seen failing; the 64 MB per-entry limit still holds |
| R3 | T23a moved forward (offline crash report). Web and mail links in books open outside the app after a tap, instead of doing nothing. Check that non-Google voice engines are visible | Forced crash can be copied from About; tests for links; a second voice engine is listed |
| R4 | Pending device and human checks for T29, T30 and T31 | Evidence saved; all three marked `done` |
| R5 | F-Droid probe: ask about the PDF library, check dependency and font licences, try a Linux release build twice and compare | Written answer, or the fallback below chosen |

### v0.6: code split
T22a, then T22b, as already written. No behaviour change; test count must not drop.

### v0.7: PDF
T13a rendering, zoom and thumbnails; T13b selection, highlights and search; T13c crop and two-page split. Add: Arabic PDF text extraction checked on real files, because letter order can be wrong; password-protected and very tall pages handled.

**If F-Droid rejects the PDF binary:** compare (a) building PDFium from source for F-Droid, (b) MuPDF, after a licence check, and (c) shipping F-Droid later with GitHub unaffected. This is your decision at that point.

### v0.8: EPUB
Start with a rule that decides which books go to Readium, tested on a set of sample books. Then T14a and T14b. A book must never switch readers after it has highlights unless its positions carry over. T14c (optional export) is dropped from v1.0.

### v0.9: background read-aloud
T17 as written, tested on the emulator with the screen off.

### v1.0-rc: release quality

| Task | Work | Done when |
|---|---|---|
| T23b | Accessibility | Every icon button described; 200% font works; contrast passes |
| T23c | Arabic reading session on 2 to 3 real books | Every issue fixed or deferred with a reason |
| T23d | Privacy statement, icon, Arabic name, complete licence list | Texts approved by you in both languages |
| T20a | Shrinking (R8), signing setup, unused permissions removed | The shrunk release APK opens every format on the emulator |
| T20b | 10,000-book benchmark; 16 KB emulator run; upgrade test keeps progress and highlights; F-Droid texts and screenshots | Results saved in `docs/evidence/T20/` |
| T24 | Your phone, using the **signed release APK** (the task currently says a debug build) | Results table complete; no crash; every blocker fixed and retested |

### v1.0: publish on GitHub (T20c)
Tag, signed APK, SHA-256 checksum, changelog in both languages, known limits. Start with one universal APK; per-ABI files only if size becomes a problem, since they complicate F-Droid.

### v1.0.x: F-Droid (R6)
Submit when the app has shown some users, or from about 2027-06-21. F-Droid's guide gives no review time.

### v1.1 and v1.2
- v1.1: T16 (several books open), T19 (CBR, after a licence check).
- In-app update check: reconsider before building. It needs internet permission, and F-Droid already delivers updates.
- v1.2: T18 (MOBI, AZW3, DjVu, DOC, RTF, ODT, CHM). Depends on obtaining the engine source.

## Release gate for v1.0

All must be true. Any "no" stops the release.

- [ ] 10 forced test runs in a row pass, on Windows and on Linux CI
- [ ] No open crash, data-loss or out-of-memory bug
- [ ] 30 minutes in a large comic, a 500-page PDF and an image-heavy EPUB without a crash
- [ ] Installing over the previous build keeps progress, highlights and settings
- [ ] Backup made on one device restores on another
- [ ] Release APK has no internet permission and no unused permission
- [ ] Phone round complete with the signed release APK
- [ ] Signing key backed up in two places and a restore tested

## Council record

Seats: Expert, Engineer, Devil's Advocate, Naive User, Maestro. Added seat: **Distribution Guardian** (owns store and platform rules; asks "who can block this install?"; never accepts a rule discovered after the code is written).

**Precedent.** [Librera](https://github.com/foobnix/LibreraReader): GPL reader, distributed on GitHub and F-Droid, with an F-Droid build based on MuPDF. *Cause:* free licences throughout make an independent build possible. *Not to copy:* its long format list. *Condition:* BookEra's native PDF code must also be acceptable to F-Droid.

**Round 1**
- **Engineer:** follow `tasks.md` as it stands and submit to both channels at v1.0.
- **Distribution Guardian (Invalid premise):** the repo is one day old and F-Droid asks for six months or proven users. Same-day launch is not a plan.
- **Devil's Advocate (Material difference):** Librera's F-Droid build is based on MuPDF; ours would carry someone else's compiled PDFium. If that is refused after T13, three sessions of PDF work are at risk.
- **Engineer revises:** GitHub first, F-Droid second, and the PDF question moves ahead of T13.

**Round 2**
- **Devil's Advocate (Counter-case):** the checks passed while two of four forced test runs failed. Ten more tasks on that base will hide real bugs.
- **Expert (Second-order effect):** the crash report is planned near the end, but it is most useful during the PDF and EPUB work.
- **Naive User:** "My comic closes itself after an hour and you want to show me a new icon?"
- **Engineer revises:** new v0.5 comes first, with tests, memory and crash report.

**Round 3**
- **Expert:** waiting for the full v1.0 means no outside feedback until launch, and the phone comes last. Emulators can miss heat, battery and manufacturer limits on background audio.
- **Devil's Advocate:** testing a debug build on the phone proves little about the shrunk release.
- **Naive User:** "If it asks me to wait 24 hours, I'm installing something else."
- **Engineer revises:** T24 uses the signed release APK, comes after shrinking, and is followed by a fix-and-retest step. The release page explains the install steps.

**Maestro's ruling**

| Idea | Ruling | Condition |
|---|---|---|
| Full v1.0 on GitHub | Survived | Your choice; all release gates apply |
| F-Droid | Downgraded to v1.0.x | Six months or proven users; PDF library accepted |
| PdfiumAndroid | Suspended on a test | R5 answered before T13 |
| Own reader + Readium | Survived | Selection rule and position safety first |
| Features before fixes | Dropped | v0.5 goes first |
| T14c export | Dropped from v1.0 | None |
| In-app update check | Suspended | Conflicts with the no-network promise |

**Step Zero: R5, the PDF question**

| Result | Action |
|---|---|
| Accepted | Build T13 on PdfiumAndroid |
| Refused | Choose a fallback before T13 |
| No answer by the end of v0.6 | Build T13 behind `DocumentEngine` so the library can be replaced; F-Droid stays at risk |

**Stop or continue:** after v0.8, if PDF or EPUB still fails its acceptance list, reopen the "smaller v1.0" option instead of adding time.

## Risks

| Risk | Response |
|---|---|
| Phone round finds serious problems late | No release date is announced before T24 passes |
| No outside feedback before launch | Plan a quick v1.0.1; ask for the crash report in the issue template |
| Signing key lost | Installed copies could no longer be updated; two backups before T20a |
| Unverified app is hard to install later | Decide before T20c; registering later is still possible |
| Someone else registers `app.bookera` first | Another reason to decide on verification early |

## What is needed from you

| When | What |
|---|---|
| Now | Approve this plan (done 2026-12-22) |
| v0.5 | Keep the emulator running for R4; approve GitHub Actions; post the F-Droid question (the agent drafts it) |
| Before v0.7 | 3 to 5 real PDFs, including Arabic text and a scan |
| Before v0.8 | 5 to 10 real EPUBs, Arabic and English, some complex |
| Before T23 | Arabic app name, icon choice, contact address for the privacy text |
| Before T20a | Create the signing key yourself, back it up twice, never share it with an agent |
| T24 | Your phone, its model and Android version |
| Before T20c | Decide on Android developer verification |
