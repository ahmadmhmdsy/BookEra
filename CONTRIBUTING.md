# Contributing to BookEra

Bug reports, ideas and translations are welcome in Arabic or English through
[issues](https://github.com/ahmadmhmdsy/BookEra/issues/new/choose). For a larger code change, please
open an issue first so we can agree on it.

## Rules that don't change

- The app stays offline, free and ad-free: no network calls, analytics or accounts.
- New libraries must be compatible with the GPLv3.
- Every text in the app exists in English (`res/values`) and Arabic (`res/values-ar`).

The reasons are in `docs/blueprint/decisions.md`, the code rules in `docs/blueprint/architecture.md`.

## Set up on Windows

You need Android Studio and an emulator or a phone with USB debugging.

```powershell
.\scripts\doctor.ps1      # check the tools (changes nothing)
.\scripts\run-app.ps1     # build, install and start the app
.\scripts\verify.ps1      # all checks; must pass before a pull request
```

On Linux and macOS: `./gradlew assembleDebug testDebugUnitTest lintDebug`. GitHub runs the same
checks on every pull request.

## Project layout

```
app/src/main/java/app/bookera/
  core/contracts/   frozen interfaces (DocumentEngine, Locator, ReaderLauncher, SpeechController)
  data/             Room, DataStore, scanning and hashing, backup, speech
  domain/           models and reading logic
  engines/          one package per format (text, fb2, docx, epub, pdf, comic)
  reader/reflow/    page layout for text books
  ui/               Compose screens
docs/blueprint/     decisions, architecture, contracts, tasks (source of truth)
docs/tasks/         one file per task
docs/releasing.md   how a version is published
scripts/            doctor, run-app, verify, device
```

## Working with a coding agent

Agents follow `AGENTS.md`: one task per session, a plan first, passing checks, and evidence in
`docs/evidence/`. Claude Code users run `.\scripts\install-claude-code.ps1` once. The next task is the
first one in `docs/blueprint/tasks.md` that isn't done.

The app was started in Google AI Studio (tasks T00–T12); that prompt is kept in `docs/ai-studio/`.
