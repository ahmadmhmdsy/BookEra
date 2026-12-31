# T20b — 10,000-book benchmark (2026-12-30, claude-code)

**Emulator numbers only — for comparison, not device performance.**

## Device and APKs

- AVD `Small_Phone`: Android 16 (API 36), `android-36.1/google_apis_playstore/x86_64`, 720x1280
  @ 320 dpi, 4 GB RAM, emulator 36.2.12, `getconf PAGE_SIZE` = 4096 (4 KB).
- Benchmark build: `app-benchmark.apk` (`benchmark` build type: R8-shrunk like release, debug-signed,
  `applicationId = app.bookera.benchmark`, `versionName = 0.5.0-benchmark`, versionCode 2),
  SHA-256 `D1F0D40525F121E0784CFBBA53F309EDC4CCEFBA27B61B27FB375CA4A2D3F97F`.
- Real app (untouched isolation target): QA release `app.bookera` 0.5.0 (vc 2), SHA-256
  `98024BE19F8B075C34EAAB10D124C1E240010823A2C98190D6E94430FAB865DD`.
- Both apps had `appops set <pkg> MANAGE_EXTERNAL_STORAGE allow` + the in-app All-Files flow
  completed. Benchmark app data is a separate app data directory; the real app was force-stopped
  before the benchmark app was installed.

## 10,000-book dataset

- `BookEra-10k.tar` (20,490,240 B): 10,000 unique TXT files of 401 B each, titles
  `Benchmark Book 00001` … `10000`.
- Pushed to `/sdcard/Download/BookEra-10k.tar` and extracted to
  `/sdcard/Download/BookEra-10k-bench/` on-device (extract + tar removal 80.1 s); tar removed.
- Small-library baseline: the 7 fixture books in `/sdcard/Download/` root
  (`sample.epub`, `arabic.epub`, `sample.fb2`, `kalila-wa-dimna.epub`,
  `tabaia-al-istibdad.epub`, `pg43007-arabic.txt`, `pg43007-arabic.epub`).

## Method

Per the T20b task plan: one benchmark app (`app.bookera.benchmark`), small-library baseline first,
then the same app with the 10,000 files added. Measurements:
- Scan wall-clock: from the `input tap` on Enable All-Files Access to the moment a `Benchmark Book`
  row appears in library search results (search screen was open with query `benchmark`; the search
  result list reacts to the DB insert when reconciliation finishes). Polled with
  `uiautomator dump` every 5 s (one dump+cat cycle measured at ~2.3–2.5 s), so the number is an
  upper bound with ~+5 s polling granularity.
- Start: `adb shell am start -W -n app.bookera.benchmark/app.bookera.MainActivity` ×3 cold
  (`am force-stop` before each) and ×3 warm (HOME, then start), `TotalTime` ms.
- Scroll: `adb shell dumpsys gfxinfo app.bookera.benchmark reset`, then 4× (swipe up 1000→400 px,
  swipe down 400→1000 px, 200 ms each), then `dumpsys gfxinfo` (percentiles / janky counts).
- Search: open library search, type `benchmark` char-by-char (160 ms apart), then time from the
  last keystroke to the first dump that shows `Benchmark Book 00001` (includes 150 ms wait, BACK to
  close the IME, and a ~2.4 s dump). The library search has no debounce (plain Flow filter).
- Memory: `adb shell dumpsys meminfo app.bookera.benchmark` (TOTAL PSS / TOTAL RSS, KiB).

The benchmark build has `BuildConfig.DEBUG = false`, so the in-app Diagnostics screen (and its
app-reported scan duration from `RingBufferLogger`) is not reachable; only external wall-clock
numbers are recorded. StrictMode is debug-only, so the benchmark build runs without it.

## Results

| Metric | Baseline (7 books) | 10,007 books |
|---|---|---|
| Full scan wall-clock (fresh benchmark app, All-Files tap → rows visible) | ~3.1 s (includes tap + 0.6 s polling) | **45.9 s** (poll granularity +5 s; OS page cache warm after earlier extract/scan) |
| Cold start `TotalTime` (ms, 3 runs) | 773 / 704 / 641 (median 704) | 833 / 828 / 780 (median 828) |
| Warm start `TotalTime` (ms, 3 runs) | 138 / 154 / 123 (median 138) | 233 / 221 / 250 (median 233) |
| Scroll: frames / janky (modern) | 172 / 85 (49.42 %) | 162 / 86 (53.09 %) |
| Scroll: janky (legacy) | 162 (94.19 %) | 153 (94.44 %) |
| Scroll: 50th / 90th / 95th / 99th percentile (ms) | 40 / 61 / 69 / 85 | 38 / 61 / 65 / 89 |
| Scroll: missed vsync / high input latency / slow UI / slow bitmap / slow draw | 5 / 154 / 58 / 0 / 83 | 7 / 130 / 54 / 2 / 76 |
| Memory: TOTAL PSS (KiB) | 50,353 (~40 MB RSS 190,824) | 81,624 (~80 MB; RSS 213,876) |
| Memory: Native Heap / Dalvik Heap (KiB) | 25,820 / 5,888 | 39,880 / 21,360 |
| Search `benchmark` (last keystroke → result visible) | instant (baseline query `book`) | upper bound 3,276 ms incl. 150 ms wait + BACK + ~2.4 s dump → ~0.6–0.8 s on-screen |

Full raw captures: `.dsh/tmp-t20b/bench/` (not committed): `baseline-*.txt/xml/png`,
`10k-*.txt/xml/png`, `timed-scan.log`, `device.txt`. Screenshots copied to evidence:
`t20b-benchmark-baseline-search.png`, `t20b-benchmark-10k-search.png`.

Notes:
- The GPU percentile lines in `dumpsys gfxinfo` show the 4950 ms clamp on this emulator (software
  GPU / no real vsync), so only the UI-thread frame percentiles above are meaningful.
- A first untimed fresh run of the 10k scan took several minutes on the emulator (files cold, and
  `uiautomator dump` polling every 8–20 s); the timed run above (45.9 s) is the recorded number,
  with page-cache state noted. After the scan, background metadata enrichment (`enqueueAfterScan`)
  continues for the 10k TXT files; cold/warm start numbers were taken after `am force-stop` (the
  enrichment worker is not restarted at launch).
- The 10,000 files are only in the benchmark folder; the real app was force-stopped during the run.

## Cleanup and isolation check

- `rm -rf /sdcard/Download/BookEra-10k-bench` (tar already removed); `/sdcard/Download` back to
  the 7 fixture files.
- `adb uninstall app.bookera.benchmark`; `pm list packages` shows only `app.bookera`.
- Real app relaunched: library UI dump before (`real-before.xml`) and after (`real-after.xml`)
  show the same 7 books in the same order, all 0 % — real library and progress untouched;
  `firstInstallTime` and `lastUpdateTime` unchanged (2026-12-30 14:37:25).
