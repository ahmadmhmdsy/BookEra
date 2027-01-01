# T20b — extra smoke on Tinydroid (API 30 compatibility layer), 2027-01-01, claude-code

Status: **PASS as an extra functional smoke on Android 11 (API 30). It does NOT test 16 KB page
size and is not a replacement for the 16 KB emulator run in
`t20b-16kb-pagesize-check.md`.**

The user asked whether `https://github.com/zhinea/tinydroid/tree/main` could be used for the
test and chose to keep the 16 KB image plan while also trying Tinydroid.

## What Tinydroid is and why it cannot cover the 16 KB check

- Tinydroid is an Android 11 (API 30) compatibility layer that runs Android apps in a process on
  the host (Windows) by providing Android framework classes and translating library calls. It has
  no kernel and no virtual machine; the host is Windows with 4 KB pages.
- 16 KB page size is a kernel/loader feature of Android 15+ devices running 64-bit apps; an
  API 30 environment (and a 4 KB host) cannot exercise ELF 16 KB alignment or a 16 KB kernel.
- So Tinydroid was used only as an extra API 30 smoke: it does not change the 16 KB result and is
  not part of the project's scripts or CI.

## Tool provenance and licence

- Release: `tinydroid-v0.11.5.zip` from
  `https://github.com/zhinea/tinydroid/releases/tag/v0.11.5`
  (sha256 `0910ddda1ae66799388774db561e46dbca3a2990ea157acf505d5259c171b941`, matches the
  release `SHA256SUMS`; exe sha256 `2035c381...`, matches).
- Licence: PolyForm Noncommercial 1.0.0 — free for personal use and for individual developers
  working alone; the owner should confirm this fits their use. It is not a project dependency.
- Local copy: `.dsh/tools/tinydroid-v0.11.5/` (untracked, not committed; never to be bundled
  with the app). Started with `--no-stats --adb 5555`; adb connected to `localhost:5555`.
- It ran on the physical Windows laptop; `HypervisorPresent` is True on this machine (Windows
  virtualization-based security), but Tinydroid started and ran fine (no VM refusal observed).
- README notes Windows Defender may flag the unsigned exe; nothing was bypassed.

## Device / app under test

- `ro.build.version.release` = 11, `sdk` = 30, model `Tinydroid`, `arm64-v8a`,
  fingerprint `tinydroid/tinydroid/tinydroid:11/TINYDROID/1:user/release-keys`, 480x854, 213 dpi.
- APK: `app/build/outputs/apk/debug/app-debug.apk` from `5ed403e` (debug build; debuggable because
  Tinydroid's adb `input`/`uiautomator dump` only work on debuggable apps). `versionName 1.0.0`,
  `versionCode 3`.
- Fixtures pushed to `/sdcard/Download/BookEraSmoke/` (same 5 files as the 16 KB smoke);
  all-files access granted via `appops` + the first-launch "Enable All-Files Access" button.

## Results

| Check | Result | Screenshot |
|---|---|---|
| Launch + library scan | PASS: 5 books listed with authors/sizes (`BookEra Fixtures`, `Unknown author`) | `t20b-tinydroid-library.png` |
| English EPUB (Readium/WebView) | PASS: cover, then "Chapter 1: Foundations", 25% | `t20b-tinydroid-epub-en.png` |
| Arabic EPUB (RTL) | PASS: "الفصل الأول: في آداب القراءة" rendered RTL | `t20b-tinydroid-epub-ar.png` |
| PDF (PDFium) | PASS: "Page 1 of 5", 5 page thumbnails; logcat `D jniPdfium: Init FPDF library` | `t20b-tinydroid-pdf.png` |
| TXT | PASS: text rendered, "Page 1 of 1 in chapter" | `t20b-tinydroid-txt.png` |
| FB2 | PASS: "Bilingual FictionBook Sample / Chapter 1: English Section" | `t20b-tinydroid-fb2.png` |
| Crash buffer after all opens | PASS: `logcat -d -b crash` empty | — |

Raw properties and commands: `t20b-tinydroid-info.txt`; UI dumps in `.dsh/tmp-t20b/tiny/`.

## Not covered

- 16 KB page size (see above; covered by the 16 KB emulator run).
- Read-aloud, background playback, backup/restore, settings and other T20a checks were not repeated
  here; the smoke covered install, library scan and opening one book of each format.
- Tinydroid's own limitations (e.g. only debuggable apps can be automated, no kernel APIs such as
  `getconf`) mean it is a convenience smoke only, not release evidence for a store listing.
