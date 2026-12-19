# Claude Code setup for BookEra

`dot-claude/` holds the project's Claude Code configuration. It lives here (not in `.claude/`)
so every tool can read and review it; copy it into `.claude/` once:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\install-claude-code.ps1
```

| File | What it does |
|---|---|
| `settings.json` | Permissions: builds, scripts, read-only/install adb and git run without prompts; push/checkout/emulator ask; secrets, `git reset --hard`, `git clean`, `adb uninstall` denied. Registers the hook below |
| `hooks/protect-paths.ps1` | Blocks edits to `core/contracts/` and secret/signing files (exit 2). Allow contract edits for one session with `BOOKERA_ALLOW_CONTRACTS=1` |
| `agents/reviewer.md` | Read-only reviewer subagent for a task's diff |
| `skills/next-task` | `/next-task [id]` — pick the next task, create its file, plan |
| `skills/verify` | `/verify [filter] [task]` — contract guard + build + unit tests |
| `skills/install-launch` | `/install-launch` — install + launch + crash check |
| `skills/device-check` | `/device-check <task>` — run [device] checks, save evidence |
| `skills/finish-task` | `/finish-task <task>` — review, status, commit, report |

`CLAUDE.md` at the repo root imports `AGENTS.md`, so Claude Code, DeepSeek Harness and other
agents follow the same rules. Edit the copies here, then re-run the install script with `-Force`.
