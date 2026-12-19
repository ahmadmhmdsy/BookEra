# BookEra — Claude Code

@AGENTS.md

## Claude Code specifics (in addition to AGENTS.md)

- Shell: prefer the PowerShell tool on Windows. Run scripts as
  `powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\<name>.ps1 ...`
  (allowed without prompts in `.claude/settings.json`).
- Project skills (type `/` to see them): `/next-task`, `/verify`, `/install-launch`,
  `/device-check <task-id>`, `/finish-task <task-id>`. Use them instead of ad-hoc commands.
- Subagents: `reviewer` (read-only review of the current task's diff against AGENTS.md and the
  task's acceptance list) — run it before `/finish-task`.
- A PreToolUse hook (`.claude/hooks/protect-paths.ps1`) blocks edits to `core/contracts/` and to
  secret files. If the user approves a contract change, they set `BOOKERA_ALLOW_CONTRACTS=1`
  for that session; never set it yourself.
- Starting the emulator or `run-app.ps1` asks first (the user usually keeps one running).
- Long builds: the first Gradle build can take several minutes; run it in the background and
  read `docs/evidence/<task>/verify-*.txt` when done.
- Plan mode is a good fit for the "show me a plan first" step of every task.
