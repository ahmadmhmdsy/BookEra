# BookEra — agent instructions (any coding agent)

Offline, free, ad-free, open-source (GPLv3) Android ebook and document reader inspired by
ReadEra, for Arabic and English readers. Kotlin, Jetpack Compose, Material 3.
Package, namespace and applicationId: `app.bookera`.

## Source of truth

- `docs/blueprint/decisions.md` — product decisions (don't contradict them)
- `docs/blueprint/architecture.md` — rules for every change
- `docs/blueprint/contracts.md` — frozen interfaces in `app/src/main/java/app/bookera/core/contracts/`
- `docs/blueprint/tasks.md` — task list and status (first task not `done` is next)
- `docs/tasks/<id>-*.md` — the task you are doing now

## How to work

1. Do **one task per session**: the one the user names.
2. Read the task file, architecture.md and contracts.md. Show a short plan (files, tests) and
   wait for the user's OK unless they said to proceed.
3. Implement only what the task asks. Don't refactor unrelated code.
4. Verify:
   - `.\scripts\verify.ps1` (contract guard, assembleDebug, unit tests, lintDebug, test counts and skip gate) must exit 0.
     Focused tests: `.\scripts\verify.ps1 -Tests "*Paginator*"`. Quick loops: add `-NoLint`. Skipped tests are
     only allowed when listed in `scripts/known-skips.txt`.
   - Run the task's `[device]` steps with `.\scripts\device.ps1`; save evidence under
     `docs/evidence/<task-id>/` (`-Task <id> -Name <what>`).
5. If the same check fails 3 times with different fixes, stop and explain.
6. Finish: set the task's `status: done` and `done-in: <agent>` (`dsh`, `claude-code`, `codex`, ...) in `docs/blueprint/tasks.md`,
   commit with message `<task-id>: <summary>`, and report: changes, check results (PASS / FAIL /
   SKIPPED / BLOCKED), and the `[human]` items for the user.

## Never

- Change anything under `core/contracts/` without explicit approval in this session
  (`scripts\contracts-check.ps1` fails the verify if you do).
- Read, print or copy signing keys, keystores, `local.properties`, `.env` or credential files.
- Start, stop or wipe emulators/AVDs, or uninstall other apps. The user keeps one device running.
- Add network calls, analytics, accounts, ads, or dependencies not allowed by decisions.md.
  New dependency: name, version, license (must be GPLv3-compatible), reason — ask first.
- Delete user files outside the project, or run `git reset --hard` / `git clean` without asking.

## Project rules (summary of architecture.md)

- Single activity (MainActivity) + Navigation Compose; the reader is a route (until T16 adds ReaderActivity).
- Layers: `ui/`, `domain/`, `data/`, `engines/`, `core/contracts/`. Manual DI via `di/AppContainer.kt`.
- Every format goes through `DocumentEngine`; UI never imports a parser directly.
- Coroutines + Flow; no disk, parsing, hashing or pagination on the main thread (StrictMode is on in debug).
- Progress, annotations and collections are keyed by `fileHash`; never delete them with a book row.
- Positions are `Locator`s with ~32 chars of text before/after; re-anchor with `resolve()`.
- All user text in `res/values/strings.xml` AND `res/values-ar/strings.xml`; start/end, never left/right.
- Colors only from `AppThemeTokens`; Arabic text must use an Arabic-capable font.
- Arabic search ignores tashkeel/tatweel and folds أ إ آ ٱ→ا, ى→ي, ة→ه (`ReaderTextUtils`).

## Environment (Windows, this repo)

- Shell commands are PowerShell. Use `.\gradlew.bat`, never a global Gradle.
- `. .\scripts\env.ps1` first: it picks the SDK that has the emulator (this machine also has an
  incomplete system-wide SDK at `C:\Users\andriod\Sdk`) and the Android Studio JDK.
- Gradle 9.3.1 (wrapper), AGP 9.1.1, Kotlin 2.4.21, compileSdk 37, minSdk 26, JDK 17+.
- AVDs live in `D:\Android\avd` (`Small_Phone`, `Nawa_Phone`, Android 36.1). Check `adb devices`.
- Arabic UI check: `.\scripts\device.ps1 -Locale ar -Launch`, then `-UiDump`.
- Android CLI (`%USERPROFILE%\.android\bin\android-cli.exe`) may help with `layout` and
  `screen capture`; its `emulator` command doesn't work on Windows.

## Agent-specific setup

| Agent | Reads | Extras |
|---|---|---|
| DeepSeek Harness (dsh) | `AGENTS.md` automatically | Skills from `~/.agents/skills/` or `.agents/skills/` |
| Claude Code | `CLAUDE.md`, which imports this file | `.claude/` (permissions, protect-paths hook, skills `/next-task` `/verify` `/install-launch` `/device-check` `/finish-task`, `reviewer` subagent). Source in `claude-code/dot-claude/`; install with `.\scripts\install-claude-code.ps1` |
| Codex, Cursor, others | `AGENTS.md` | Use the same scripts; no extra setup |
