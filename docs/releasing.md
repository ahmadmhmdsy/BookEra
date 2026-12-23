# Releasing BookEra

Pushing a version tag does everything: `.github/workflows/release.yml` tests the app, builds the
APK, checks that it has no internet permission, signs it, and publishes it on GitHub Releases with
a SHA-256 file and the notes from `CHANGELOG.md`. Versions below 1.0 are marked as pre-releases.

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
4. Tag that commit and push the tag:

   ```powershell
   git tag v1.0.0
   ```
   ```powershell
   git push origin v1.0.0
   ```

If the workflow stops, nothing was published: fix the cause and run it again from the Actions tab.
If the fix needs a new commit, use a new version number.
