# T20b — 16 KB page-size compatibility check (2026-12-30, updated 2027-01-01, claude-code)

Status: **PASS on a 16 KB page-size Android 16 emulator image (runtime check done 2027-01-01).
The earlier "not possible on this machine" gap is closed for the emulator. A physical 16 KB device
and the Play pre-launch report are still left for the owner (`[human]` at the end).**

Requirement: Google Play requires apps targeting Android 15+ (this app: `targetSdk = 36`,
`compileSdk = 37`; at the time of the first check `versionName 0.5.0`, `versionCode 2`; runtime
smoke below used the 1.0.0 release candidate `versionName 1.0.0`, `versionCode 3`) to support
16 KB memory pages.

## What was checked

### 1. APK zip alignment (`zipalign -c -P 16 -v 4`, build-tools 36.0.0)

| APK | Result |
|---|---|
| `app/build/outputs/apk/release/app-release-unsigned.apk` (0.5.0) | Verification successful (all `lib/*.so` 16 KB zip-aligned, page-aligned entries OK) |
| `app/build/outputs/apk/benchmark/app-benchmark.apk` | Verification successful |
| `.dsh/tmp-t20b/q16k/bookera-1.0.0-qa.apk` (1.0.0 release build, debug-signed QA copy) | Verification successful, exit 0 (2027-01-01) |

### 2. ELF `PT_LOAD` p_align of every `lib/*.so` in the release APK

Parsed ELF program headers directly from the APK entries:

| ABI | libandroidx.graphics.path.so | libdatastore_shared_counter.so | libpdfium.so | libpdfiumandroid.so |
|---|---|---|---|---|
| arm64-v8a | 16384 | 16384 | 16384 | 16384 |
| x86_64 | 16384 | 16384 | 16384 | 16384 |
| armeabi-v7a | 16384 | 16384 | 4096 | 4096 |
| x86 | 16384 | 16384 | 4096 | 4096 |

All 64-bit libraries (arm64-v8a, x86_64) are 16 KB aligned. The 32-bit `libpdfium.so` /
`libpdfiumandroid.so` (from the PDFium dependency) are 4 KB aligned; 16 KB page-size Android
devices run 64-bit apps only, so these 32-bit libraries are not loaded there, but Play Console's
pre-launch report should be watched for any warning about them.

### 3. Emulator / device page size (2026-12-30)

- Attached AVD: `Small_Phone` (android-36.1, google_apis_playstore, x86_64, 720x1280, 320 dpi,
  4 GB RAM) -> `adb shell getconf PAGE_SIZE` = **4096** (4 KB pages).
- Installed system images (`sdkmanager --list_installed`): only
  `system-images;android-36.1;google_apis_playstore;x86_64` (4 KB) and android-25 x86; no
  `*_ps16k` image was installed then.

### 4. Runtime smoke on a real 16 KB page-size image (2027-01-01)

The user asked to install a 16 KB `ps16k` image and run the smoke. Image installed with
`sdkmanager "system-images;android-36;google_apis_playstore_ps16k;x86_64"` (rev 7) into the SDK at
`C:\Users\Ahmad Mahmoud\AppData\Local\Android\Sdk`. A **new dedicated AVD `BookEra_16k`** was
created (`avdmanager create avd -k "system-images;android-36;google_apis_playstore_ps16k;x86_64" -d pixel_5`)
under `D:\Android\avd`; `Small_Phone` and `Nawa_Phone` were not touched. It was booted headless on
port 5584 (`-no-window -no-snapshot -no-audio -no-boot-anim -port 5584`), used, and stopped after
the smoke.

Device proof:

- `adb -s emulator-5584 shell getconf PAGE_SIZE` = **16384**
- kernel `Linux localhost 6.6.66-android15-8-gd0c43a640eab-ab13812146 #1 SMP PREEMPT ... x86_64`
- Android 16 (API 36), model `sdk_gphone16k_x86_64`, `x86_64,arm64-v8a`,
  fingerprint `google/sdk_gphone16k_x86_64/emu64xa16k:16/BE2A.250530.026.F3/13894323:user/dev-keys`
- 1080x2340, 420 dpi

APK under test: `app/build/outputs/apk/release/app-release-unsigned.apk` from `5ed403e`
(1.0.0, `versionCode 3`, 23,640,918 bytes), signed with the **debug** keystore as a local QA copy
(`.dsh/tmp-t20b/q16k/bookera-1.0.0-qa.apk`, certificate SHA-256
`c4a103636f460152cf1353b3afca99bf9b41740c75412b6db28d07546bc86094`, same as the T20a QA copy).
No release signing key was created, read or copied; this APK is not distributable.

Fixtures pushed to `/sdcard/Download/BookEra16k/` from `.dsh/tmp-t20b/pk16k/`: `sample.epub`,
`arabic.epub`, `sample.fb2`, `sample.pdf` (5-page minimal PDF generated for this check), `sample.txt`.
All-files access granted with `adb shell appops set app.bookera MANAGE_EXTERNAL_STORAGE allow`
and the first-launch "Enable All-Files Access" tap.

| Check | Result | Evidence |
|---|---|---|
| Install release QA APK | PASS (`Success`, versionName 1.0.0, versionCode 3) | — |
| Library scan of 5 fixtures | PASS: 5 books shown (EN EPUB, AR EPUB, FB2, PDF with rendered cover, TXT) | `t20b-16kb-library.png` |
| Open EPUB EN (Readium/WebView) | PASS: cover, then "Chapter 1: Foundations", 25% | `t20b-16kb-epub-en.png` |
| Open EPUB AR (RTL + tashkeel) | PASS: "الفصل الأول: في آداب القراءة" rendered RTL | `t20b-16kb-epub-ar.png` |
| Open PDF (PDFium native library) | PASS: "BookEra Sample PDF - Page 1 of 5" with 5 page thumbnails; next page -> "Page 2 of 5", 25%; logcat `D jniPdfium: Init FPDF library` | `t20b-16kb-pdf.png` |
| Open TXT | PASS: fixture text rendered, "Page 1 of 1 in chapter" | `t20b-16kb-txt.png` |
| Open FB2 | PASS: "Bilingual FictionBook Sample / Chapter 1: English Section" | `t20b-16kb-fb2.png` |
| Read aloud (TXT) | PASS to start: playback controls 1/3, Pause, Stop, Speed & pitch 1.00x; Google TTS synthesized (`TTS dispatch: en-us-x-iog-seanet-embedded`) | `t20b-16kb-readaloud.png` |
| Crash / native linker errors | PASS: `logcat -d -b crash` empty; no FATAL, `UnsatisfiedLinkError`, `dlopen` or PDFium errors | `t20b-16kb-smoke-info.txt` |

Raw values and exact commands are in `t20b-16kb-smoke-info.txt`; screenshots and UI dumps are in
`docs/evidence/T20/` (`t20b-16kb-*.png`) and `.dsh/tmp-t20b/q16k/`.

Notes:
- Read-aloud was checked to start and synthesize; actual audible output on the emulator was not
  listened to by the agent.
- The zip alignment was re-checked on the 1.0.0 QA copy; the ELF table above was taken from the
  0.5.0 release APK, which has the same dependency set (no dependency changes in 1.0.0).
- An extra API 30 smoke on the third-party Tinydroid compatibility layer was also run at the
  user's request; it cannot test 16 KB pages (no kernel) and is recorded separately in
  `t20b-tinydroid-api30-smoke.md`.

## What is still NOT verified / `[human]` items

1. **Physical 16 KB page-size device** (Android 15+ with a 16 KB kernel): not run here — only the
   official 16 KB x86_64 emulator image was exercised.
2. **Play Console pre-launch report** on a 16 KB device: watch for any warning about the 32-bit
   `libpdfium*.so` (4 KB `p_align`) or RELRO end alignment.
3. **Audible read-aloud output** on a 16 KB device: the agent only checked that playback starts and
   TTS synthesizes.
4. The 16 KB runtime smoke used a debug-signed QA copy of the release build, not the signed release
   the owner publishes with their own key (the signed release still needs the owner's key/secrets
   setup from T20a; no tag or release was created).
