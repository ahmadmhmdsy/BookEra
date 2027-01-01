# Releasing BookEra

Pushing a version tag does everything: `.github/workflows/release.yml` tests the app, builds the
shrunk release APK, checks its permission list, signs it, and publishes it on GitHub Releases with
a SHA-256 file and the notes from `CHANGELOG.md`. Versions below 1.0,
and tags with a suffix such as `v1.0.0-rc1`, are marked as pre-releases.
The same build, tests and permission checks run as a dry run on pull requests that change the
workflow, and on demand with `gh workflow run release.yml`; a dry run neither signs nor publishes.

The release build is shrunk by R8. `app/proguard-rules.pro` keeps the native-library boundary
(PdfiumAndroid/native methods) and Readium's WebView bridge, and the R8 mapping file is uploaded
with the build artifact so crash reports can be retraced. The build job also enforces the
permission list: no internet permission and nothing beyond the six permissions BookEra uses
(all-files access, legacy read access, foreground service, media-playback foreground service,
notifications and wake lock) plus AndroidX's internal signature permission.
`.github/workflows/release-compare.yml` rebuilds the unsigned release APK twice and compares the
bytes; it runs on pull requests that change the release build and can be started by hand.

### Benchmark build, store metadata and 16 KB pages

`app/build.gradle.kts` has a non-shipping `benchmark` build type (release-like R8 shrinking, debug
signing, `applicationIdSuffix = ".benchmark"`): it lets a 10,000-book library be scanned in its own
app data without touching the real install. Never publish an APK built from it. The T20b numbers,
method and the 16 KB page-size gap are in `docs/evidence/T20/t20b-benchmark.md` and
`docs/evidence/T20/t20b-16kb-pagesize-check.md`. Store texts and phone screenshots for
F-Droid/fastlane live in `fastlane/metadata/android/en-US/` and `fastlane/metadata/android/ar/`
(checked in `docs/evidence/T20/t20b-fastlane-check.md`). The 64-bit native libraries are 16 KB
aligned and the APK passes `zipalign -c -P 16`. The runtime smoke also passed on a 16 KB
page-size Android 16 emulator image (`system-images;android-36;google_apis_playstore_ps16k;x86_64`,
AVD `BookEra_16k`, `getconf PAGE_SIZE` = 16384): 1.0.0 release QA copy scanned and opened EPUB
(EN/AR), PDF (PDFium), TXT and FB2 with no crash or linker error. A physical 16 KB device and the
Play Console pre-launch report are still worth checking by the owner before release; the 32-bit
`libpdfium*.so` stay 4 KB aligned (not loaded on 16 KB 64-bit devices). Details in
`docs/evidence/T20/t20b-16kb-pagesize-check.md`.

### Retracing a crash report

The R8 mapping file is never committed. Each Release run uploads it in the `unsigned` artifact
next to the APK and the notes. To turn the obfuscated names in a crash report back into class,
method and line names, download `mapping.txt` from the **same** Release run that produced the
installed APK and run the SDK's retrace tool:

```powershell
& "$env:ANDROID_HOME\cmdline-tools\latest\bin\retrace.bat" -verbose mapping.txt crash-trace.txt
```

The crash report in About and the mapping from a different version will not match; keep the
mapping file for every published release alongside its APK. The mapping file lists internal
class and method names, so it is for maintainers, not for attaching to public issues.

## Once: the signing key

The owner does this, never a coding agent. Android only installs an update signed with the same
key, so **losing the key means nobody can update**. Keep two offline backups.

1. Create the key, outside the project. It asks for a password and a name; the name becomes public
   in every APK, so `BookEra` is enough.

   ```powershell
   & "$env:ProgramFiles\Android\Android Studio\jbr\bin\keytool.exe" -genkeypair -v -storetype PKCS12 -keystore "$HOME\bookera-release.p12" -alias bookera -keyalg RSA -keysize 4096 -validity 10000
   ```

2. Give GitHub the key and its password. The second command asks for the password.

   ```powershell
   [Convert]::ToBase64String([IO.File]::ReadAllBytes("$HOME\bookera-release.p12")) | gh secret set RELEASE_KEYSTORE_BASE64
   ```
   ```powershell
   gh secret set RELEASE_KEYSTORE_PASSWORD
   ```
   ```powershell
   gh secret set RELEASE_KEY_ALIAS --body bookera
   ```

3. Copy `bookera-release.p12` to two safe places, store the password apart from them, and check
   that one copy opens.

GitHub never shows a secret again, so it is not a backup.

## Every version

1. In `app/build.gradle.kts` set `versionName` and raise `versionCode` by at least 1.
2. Add a `## <version>` section at the top of `CHANGELOG.md`, in English and Arabic.
3. Merge to `main` with green checks. For 1.0, finish the release gate in
   `docs/plans/2026-12-22-release-plan.md` first.
   A test version can come before it: tag `v1.0.0-rc1` while `versionName` is `1.0.0`. The final
   `v1.0.0` then needs a higher `versionCode` (rc1 is 3, so 4 or more), so that it installs over the
   test version, and a `CHANGELOG.md` section that no longer calls it a test version.
4. Tag that commit and push the tag:

   ```powershell
   git tag v1.0.0
   ```
   ```powershell
   git push origin v1.0.0
   ```

If the workflow stops, nothing was published: fix the cause and run it again from the Actions tab.
If the fix needs a new commit, use a new version number.
