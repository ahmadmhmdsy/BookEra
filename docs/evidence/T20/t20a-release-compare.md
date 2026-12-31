# T20a — Release build comparison (Linux CI)

Result: **PASS** — two clean Linux builds of the same commit are byte-for-byte identical.
Two runs cover the T20a push and its follow-up:

| Run | Commit | What changed | Result |
|---|---|---|---|
| [52091137373](https://github.com/ahmadhmhmdsy/BookEra/actions/runs/52091137373) | `e04aef8` | T20a R8 release shrinking | `IDENTICAL`, sha256 `dc1fc9e2739a9cdd5939bae5811c277cef4bb8ce3bc4d654270026c61dee9458`, 569 entries |
| [52093011543](https://github.com/ahmadhmhmdsy/BookEra/actions/runs/52093011543) | `5d5519b` | widen the Readium test wait (15 s → 60 s), add manual release dry run | `IDENTICAL`, sha256 `fa07e9101acd5c843efcba298798031bb12373f246e6a53a12fc63f1b079ec1d`, 569 entries |

Workflow: **Release build comparison** (`.github/workflows/release-compare.yml`); trigger: pull
request #4. Both builds run `--no-build-cache` in separate jobs on separate runners.

## What the compare job printed (run 52093011543)

```
first  sha256=fa07e9101acd5c843efcba298798031bb12373f246e6a53a12fc63f1b079ec1d entries=569
second sha256=fa07e9101acd5c843efcba298798031bb12373f246e6a53a12fc63f1b079ec1d entries=569
native library: lib/arm64-v8a/libandroidx.graphics.path.so
native library: lib/arm64-v8a/libdatastore_shared_counter.so
native library: lib/arm64-v8a/libpdfium.so
native library: lib/arm64-v8a/libpdfiumandroid.so
native library: lib/armeabi-v7a/libandroidx.graphics.path.so
native library: lib/armeabi-v7a/libdatastore_shared_counter.so
native library: lib/armeabi-v7a/libpdfium.so
native library: lib/armeabi-v7a/libpdfiumandroid.so
native library: lib/x86/libandroidx.graphics.path.so
native library: lib/x86/libdatastore_shared_counter.so
native library: lib/x86/libpdfium.so
native library: lib/x86/libpdfiumandroid.so
native library: lib/x86_64/libandroidx.graphics.path.so
native library: lib/x86_64/libdatastore_shared_counter.so
native library: lib/x86_64/libpdfium.so
native library: lib/x86_64/libpdfiumandroid.so
IDENTICAL
```

Run 52093011543: `build (one)` completed 10:17:04Z, `build (two)` 10:18:11Z, `compare`
10:18:26Z. Both downloaded artifact archives are 14,596,665 bytes; in the first run they were
14,596,659 bytes. The `sha256` printed by `scripts/compare-apks.py` is the digest of the
**unsigned release APK** inside each artifact; the script compares the whole APK bytes and every
ZIP entry (names, order and timestamps) and prints `IDENTICAL`.

## Why the hash differs between the two runs

The release APK embeds `META-INF/version-control-info.textproto` with the git revision (AGP's
`extractReleaseVersionControlInfo`; confirmed by reading the entry from the local
`app-release-unsigned.apk`). A different commit therefore produces a different APK hash; the
reproducibility claim is that two independent builds of **one commit** match, which both runs
show. The 569-entry count and the four native libraries in four ABIs are unchanged.

## Scope and limits

- This proves the **Linux CI** release build is reproducible from source with R8 shrinking and
  resource shrinking on. The local Windows APK (`5DB7B17B…`, 23,640,474 bytes) was not compared
  with Linux: different host toolchains and ZIP packaging can produce different container bytes.
  The relevant reproducibility check is two independent Linux runners, which is what this workflow
  does.
- First Release-workflow run [52091137419](https://github.com/ahmadhmhmdsy/BookEra/actions/runs/52091137419)
  failed in `testDebugUnitTest` on a 15 s wall-clock timeout in `ReadiumReaderViewModelTest`
  while the same tests passed in Android checks run
  [52091137368](https://github.com/ahmadhmhmdsy/BookEra/actions/runs/52091137368). The Release job
  runs the whole suite beside R8; the wait was widened to 60 s in `5d5519b` (test logic
  unchanged) and the dry run re-ran. On `5d5519b`: Release run
  [52093011519](https://github.com/ahmadhmhmdsy/BookEra/actions/runs/52093011519) **success**
  (`BUILD SUCCESSFUL in 10m 13s`, 92 tasks, permission gate passed, unsigned artifact
  21,121,150 bytes), Android checks run
  [52093011510](https://github.com/ahmadhmhmdsy/BookEra/actions/runs/52093011510) **success**,
  and comparison run [52093011543](https://github.com/ahmadhmhmdsy/BookEra/actions/runs/52093011543)
  **success**. See `t20a-release-smoke.md` and `docs/tasks/T20a-release-hardening.md`.
- The release APK has not been signed by the owner's release key (no key/secrets yet); this
  workflow compares the unsigned build. Signing and publishing are covered in
  `docs/releasing.md` and remain `[human]` items.
