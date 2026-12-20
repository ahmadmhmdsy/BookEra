# BookEra

Offline, free, ad-free, open-source (GPLv3) Android reader for books and documents, in Arabic
and English. Inspired by ReadEra; original code, name and design.

**Formats today:** TXT, FB2, DOCX, EPUB (simple books), PDF (pages, no text yet), CBZ.
**Coming:** PDF text/highlights (PDFium), full EPUB (Readium), MOBI/AZW3, DjVu, DOC, RTF, ODT,
CHM (OpenReadEra), CBR. See `docs/blueprint/tasks.md`.

## Privacy

BookEra is offline by design. v1 makes no network calls: no ads, accounts, analytics, or in-app
update check, and read-aloud uses only voices installed on the device. Books stay in their original
folders; the app never copies or uploads them. An optional in-app update check is planned for v1.1.

## Run it (Windows)

Requirements: Android Studio (for the SDK and its bundled JDK), one emulator (AVD) or a phone
with USB debugging.

```powershell
cd E:\antigravity_projects\book_era
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\doctor.ps1      # check the toolchain (read-only)
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\run-app.ps1     # emulator if needed + build + install + launch
```

`run-app.ps1 -Avd Nawa_Phone -ColdBoot` picks another emulator or skips its snapshot.

By hand:

```powershell
. .\scripts\env.ps1                     # picks the SDK that has the emulator + Android Studio's JDK
.\gradlew.bat assembleDebug
.\gradlew.bat testDebugUnitTest
.\scripts\device.ps1 -Install -Launch
```

## Project layout

```
app/src/main/java/app/bookera/
  core/contracts/   frozen interfaces (DocumentEngine, Locator, ReaderLauncher, SpeechController)
  data/             Room, DataStore, scanning + hashing, backup, speech, debug tools
  engines/          one package per format family (text, fb2, docx, epub, pdf, comic)
  reader/reflow/    StaticLayout paginator
  ui/               Compose screens (library, reader, settings, diagnostics, about)
docs/blueprint/     decisions, architecture, contracts, tasks, route (source of truth)
docs/tasks/         the task being worked on
scripts/            doctor, env, run-app, verify, device, contracts-check, start-emulator
AGENTS.md           rules for coding agents (DeepSeek Harness, Claude Code, Codex, ...)
```

## Working with an agent

Agents follow `AGENTS.md`: one task per session, plan first, `scripts\verify.ps1` must pass,
device checks with `scripts\device.ps1`, evidence in `docs/evidence/`. Next task:
`docs/tasks/T21a-cleanup.md`.

- **DeepSeek Harness:** open `dsh web` in this folder; it reads `AGENTS.md`.
- **Claude Code:** run `.\scripts\install-claude-code.ps1` once, then `claude` in this folder;
  `CLAUDE.md` imports `AGENTS.md`, and `/next-task`, `/verify`, `/install-launch`,
  `/device-check`, `/finish-task` are available.
- **Others (Codex, Cursor, ...):** read `AGENTS.md`; same scripts.

## History

Built first in Google AI Studio (tasks T00–T12, Dec 2026), then moved to local development.
The AI Studio prompt is kept in `docs/ai-studio/`.

## License

BookEra is free software licensed under the GNU General Public License v3.0. The full text is
in [`LICENSE`](LICENSE) at the repository root and is bundled inside the app as
`assets/gpl-3.0.txt`; About → Open Source License shows it.
