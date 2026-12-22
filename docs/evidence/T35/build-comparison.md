# Two Linux release builds compared (2026-12-22)

- Workflow: `.github/workflows/release-compare.yml`, run 51052734717, on commit `034f8d0`.
- Two separate jobs each built the unsigned release APK from a clean checkout; a third job compared them with `scripts/compare-apks.py`.
- Result: **identical, byte for byte**. There are no differences to list.

| Build | SHA-256 | Entries |
|---|---|---|
| first | `634fc915beb5d558d9cbefb9a603b19cb4e3f97b88de50fd0c0031af74a93092` | 650 |
| second | `634fc915beb5d558d9cbefb9a603b19cb4e3f97b88de50fd0c0031af74a93092` | 650 |

Native libraries inside, each for arm64-v8a, armeabi-v7a, x86 and x86_64: `libandroidx.graphics.path.so`,
`libdatastore_shared_counter.so`, `libpdfium.so`, `libpdfiumandroid.so`. All of them come prebuilt from Maven packages.

What this does not show: both builds ran on the same kind of GitHub machine, at the same path and with the same JDK. A build on
F-Droid's own server, or on Windows, was not compared. T36 checks that before publishing.
