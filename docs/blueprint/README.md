# BookEra blueprint

The source of truth for what BookEra is and what's left to build. Agents read these before
any change (see `AGENTS.md` at the repo root).

| File | Contents |
|---|---|
| `decisions.md` | Product decisions (license, languages, formats, distribution, out of scope) |
| `architecture.md` | Rules every change follows (layers, threading, i18n/RTL, theme tokens) |
| `contracts.md` | Frozen interfaces in `app/src/main/java/app/bookera/core/contracts/` |
| `tasks.md` | All tasks with status; the first task that isn't `done` is next |
| `route.md` | Where each part is built (AI Studio, then local) and in what order |

Task format and tags: android-app-blueprint skill, `references/task-format.md`.
`../ai-studio/` keeps the AI Studio-era prompt for reference.
