# T20b — 16 KB page-size compatibility check (2026-12-30, claude-code)

Status: **build-side checks pass for 64-bit ABIs; runtime check on a 16 KB page-size image is NOT
possible on this machine (no 16 KB system image installed). Gap remains open — `[human]` step at
the end.**

Requirement: Google Play requires apps targeting Android 15+ (this app: `targetSdk = 36`,
`compileSdk = 37`, `versionName 0.5.0`, `versionCode 2`) to support 16 KB memory pages.

## What was checked

### 1. APK zip alignment (`zipalign -c -P 16 -v 4`, build-tools 36.0.0)

| APK | Result |
|---|---|
| `app/build/outputs/apk/release/app-release-unsigned.apk` | Verification successful (all `lib/*.so` 16 KB zip-aligned, page-aligned entries OK) |
| `app/build/outputs/apk/benchmark/app-benchmark.apk` | Verification successful |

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

### 3. Emulator / device page size

- Attached AVD: `Small_Phone` (android-36.1, google_apis_playstore, x86_64, 720x1280, 320 dpi,
  4 GB RAM) -> `adb shell getconf PAGE_SIZE` = **4096** (4 KB pages).
- Installed system images (`sdkmanager --list_installed`): only
  `system-images;android-36.1;google_apis_playstore;x86_64` (4 KB) and android-25 x86; no
  `*_ps16k` image is installed. AVDs present: `Small_Phone`, `Nawa_Phone`, `rc-plan2`.
- Therefore the release APK could not be booted and exercised on a 16 KB page-size kernel.

## What is NOT verified

- Installing and running the QA release APK on a 16 KB page-size emulator/device (library scan,
  open PDF/EPUB/TXT/FB2, read-aloud) — a 16 KB system image is required.

## `[human]` step to close the gap

1. Install a 16 KB page-size image (Android 16 / API 36, `ps16k`), e.g.:
   `sdkmanager "system-images;android-36;google_apis_playstore_ps16k;x86_64"`
   (exact image name depends on what the SDK repository offers; emulator is 36.2.12).
2. Create and boot an AVD from it; confirm `adb shell getconf PAGE_SIZE` = `16384`.
3. Install the QA release APK from `docs/evidence/T20/` / `.dsh/tmp-t20b/` and run the T20a
   release smoke (library, PDF, EPUB reflow/Readium, TXT, FB2, read-aloud).
4. Record the result here; only then can the T20b "16 KB page-size check" be checked.
